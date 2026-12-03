package com.example.DormlyBackend.incident;

import com.example.DormlyBackend.exception.code.ErrorCode;
import com.example.DormlyBackend.exception.factory.ExceptionFactory;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.example.DormlyBackend.incident.IncidentApi.*;
import static com.example.DormlyBackend.incident.IncidentStore.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class IncidentNotices {
    private final IncidentStore store;
    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;

    public record Notice(String id, UUID incidentId, String incidentCode, String title, Status status,
                         Kind kind, String message, Instant createdAt, Instant readAt) {}

    private static final String NOTICE_FIELDS = """
            n.id, n.user_id, n.incident_id, i.code, u.title_snapshot, u.status_snapshot, u.kind, u.message,
            n.created_at, n.read_at
            """;
    private static final String NOTICE_FROM = """
            FROM incident_notices n JOIN incidents i ON i.id = n.incident_id
            JOIN incident_updates u ON u.id = n.update_id AND u.incident_id = n.incident_id
            """;
    private static final String ID_PREFIX = "incident-";

    public Page<Delivery> deliveries(UUID incident, UUID update, DeliveryChannel channel, DeliveryStatus status,
                                     PageRequest page) {
        store.get(incident, false);
        var args = params("incident", incident, "update", update, "channel", channel, "status", status);
        List<String> filters = new ArrayList<>(List.of("n.incident_id = :incident"));
        if (update != null) {
            filters.add("n.update_id = :update");
        }
        if (channel != null) {
            filters.add("n.channel = :channel");
        }
        if (status != null) {
            filters.add("n.status = :status");
        }
        return store.page("n.*, u.full_name, a.sequence",
                "FROM incident_notices n JOIN users u ON u.id = n.user_id JOIN incident_updates a ON a.id = n.update_id",
                filters, "a.sequence DESC, u.full_name, n.id", args, page,
                (rs, row) -> new Delivery(uuid(rs, "user_id"), rs.getString("full_name"), rs.getString("room_name"),
                        rs.getLong("sequence"), enumeration(rs, "channel", DeliveryChannel.class),
                        enumeration(rs, "status", DeliveryStatus.class), rs.getInt("attempts"),
                        rs.getString("last_error"), instant(rs, "sent_at")));
    }

    public long unreadCount(UUID viewer) {
        Long count = jdbc.queryForObject("""
                SELECT COUNT_BIG(*) FROM incident_notices WHERE user_id = :viewer AND read_at IS NULL
                """, params("viewer", viewer), Long.class);
        return count == null ? 0 : count;
    }

    @Transactional
    public Notice markRead(UUID viewer, String noticeId) {
        UUID id = parseId(noticeId);
        var notice = getNotice(id, true);
        if (!notice.userId().equals(viewer)) {
            throw ExceptionFactory.business(ErrorCode.INCIDENT_FORBIDDEN);
        }
        if (notice.notice().readAt() != null) {
            return notice.notice();
        }

        jdbc.update("""
                UPDATE incident_notices SET read_at = :now WHERE id = :id AND user_id = :viewer AND read_at IS NULL
                """, params("now", clock.instant(), "id", id, "viewer", viewer));
        return getNotice(id, false).notice();
    }

    private OwnedNotice getNotice(UUID id, boolean lock) {
        String from = lock ? NOTICE_FROM.replace("incident_notices n", "incident_notices n WITH (UPDLOCK, ROWLOCK)") : NOTICE_FROM;
        return jdbc.query("SELECT " + NOTICE_FIELDS + from + " WHERE n.id = :id", params("id", id),
                        (rs, row) -> new OwnedNotice(uuid(rs, "user_id"), readNotice(rs)))
                .stream().findFirst().orElseThrow(() -> ExceptionFactory.notFound(ErrorCode.INCIDENT_NOT_FOUND, "Incident notice"));
    }

    private static Notice readNotice(ResultSet rs) throws SQLException {
        return new Notice(ID_PREFIX + uuid(rs, "id"), uuid(rs, "incident_id"), rs.getString("code"),
                rs.getString("title_snapshot"), enumeration(rs, "status_snapshot", Status.class),
                enumeration(rs, "kind", Kind.class), rs.getString("message"), instant(rs, "created_at"), instant(rs, "read_at"));
    }

    private static UUID parseId(String value) {
        if (value.startsWith(ID_PREFIX) && value.length() == ID_PREFIX.length() + 36) {
            try {
                return UUID.fromString(value.substring(ID_PREFIX.length()));
            } catch (IllegalArgumentException ignored) {
                // Treat malformed opaque IDs as unknown notices.
            }
        }
        throw ExceptionFactory.notFound(ErrorCode.INCIDENT_NOT_FOUND, "Incident notice");
    }

    private record OwnedNotice(UUID userId, Notice notice) {}
}
