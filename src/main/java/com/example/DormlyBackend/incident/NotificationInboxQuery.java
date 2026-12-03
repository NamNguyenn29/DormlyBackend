package com.example.DormlyBackend.incident;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static com.example.DormlyBackend.incident.IncidentApi.Kind;
import static com.example.DormlyBackend.incident.IncidentApi.Status;
import static com.example.DormlyBackend.incident.IncidentStore.*;

@Repository
@RequiredArgsConstructor
public class NotificationInboxQuery {
    private static final String INCIDENT_NOTICES = """
            SELECT CONCAT('incident-', LOWER(CONVERT(VARCHAR(36), n.id))) AS opaque_id, 'INCIDENT' AS notice_type,
                u.title_snapshot AS title, u.message, n.created_at, n.inbox_created_at AS sort_at,
                NULL AS dispatch_order, n.incident_id, i.code AS incident_code, u.status_snapshot,
                u.kind, n.read_at
            FROM incident_notices n JOIN incidents i ON i.id = n.incident_id
            JOIN incident_updates u ON u.id = n.update_id AND u.incident_id = n.incident_id
            WHERE n.user_id = :viewer
            """;
    private static final String GENERAL_NOTICES = """
            SELECT n.event_id, 'GENERAL', n.subject, n.message, n.created_at, n.created_at, n.id,
                NULL, NULL, NULL, NULL, NULL
            FROM notification_log n
            WHERE n.recipient_user_id = :viewer
            AND NOT EXISTS (SELECT 1 FROM notification_log earlier
                WHERE earlier.dispatch_id = n.dispatch_id AND earlier.recipient_user_id = n.recipient_user_id
                  AND earlier.id < n.id)
            """;

    private final IncidentStore store;

    public Page<Entry> list(UUID viewer, boolean unreadOnly, PageRequest page) {
        String sources = unreadOnly ? INCIDENT_NOTICES + " AND n.read_at IS NULL"
                : INCIDENT_NOTICES + " UNION ALL " + GENERAL_NOTICES;
        return store.page("inbox.*", "FROM (" + sources + ") inbox", List.of(),
                "sort_at DESC, dispatch_order DESC, opaque_id DESC", params("viewer", viewer), page, this::read);
    }

    private Entry read(ResultSet row, int index) throws SQLException {
        boolean incident = "INCIDENT".equals(row.getString("notice_type"));
        Instant createdAt = incident ? instant(row, "created_at") :
                row.getTimestamp("created_at").toLocalDateTime().atZone(ZoneId.systemDefault()).toInstant();
        return new Entry(row.getString("opaque_id"), incident, row.getString("title"), row.getString("message"),
                createdAt, uuid(row, "incident_id"), row.getString("incident_code"),
                enumeration(row, "status_snapshot", Status.class), enumeration(row, "kind", Kind.class),
                instant(row, "read_at"));
    }

    public record Entry(String id, boolean incident, String title, String message, Instant createdAt,
                        UUID incidentId, String incidentCode, Status status, Kind kind, Instant readAt) {}
}
