package com.example.DormlyBackend.incident;

import com.example.DormlyBackend.service.BuildingTree;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.example.DormlyBackend.incident.IncidentStore.*;

@Repository
@RequiredArgsConstructor
class IncidentAudience {
    private static final String CURRENT_STAY = "a.start_date <= :localNow AND (a.end_date IS NULL OR a.end_date > :localNow)";
    private static final String AFFECTED_RESIDENTS = """
            SELECT a.user_id, b.name AS room_name, 1 AS affected
            FROM room_assignments a JOIN building_nodes b ON b.id = a.room_node_id
            JOIN OPENJSON(:roomScope) WITH (node_id UNIQUEIDENTIFIER '$') scope ON scope.node_id = a.room_node_id
            WHERE
            """ + CURRENT_STAY;
    private static final String ELIGIBLE = """
            u.is_active = 1
            AND EXISTS (SELECT 1 FROM user_roles ur JOIN roles r ON r.id = ur.role_id
                        WHERE ur.user_id = u.id AND UPPER(r.name) = 'USER')
            AND NOT EXISTS (SELECT 1 FROM user_roles ur JOIN roles r ON r.id = ur.role_id
                            WHERE ur.user_id = u.id AND UPPER(r.name) = 'MANAGER')
            """;
    static final String LINKED_REPORTER = """
            EXISTS (SELECT 1 FROM incident_ticket_links l JOIN tickets t ON t.id = l.ticket_id
                    WHERE l.incident_id = i.id AND l.unlinked_at IS NULL AND t.reporter_id = :viewer)
            """;
    static final String PRIOR_RECIPIENT = """
            EXISTS (SELECT 1 FROM incident_notices n WHERE n.incident_id = i.id AND n.user_id = :viewer)
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final IncidentStore store;

    List<Recipient> residents(Set<UUID> scope, Instant now) {
        return selectRecipients(AFFECTED_RESIDENTS, null, scope, now);
    }

    List<Recipient> recipients(UUID incident, Set<UUID> scope, boolean includePrior, Instant now) {
        String sources = AFFECTED_RESIDENTS + """
                 UNION ALL
                SELECT t.reporter_id, b.name, 0 FROM incident_ticket_links l
                JOIN tickets t ON t.id = l.ticket_id
                LEFT JOIN building_nodes b ON b.id = t.building_node_id
                WHERE l.incident_id = :id AND l.unlinked_at IS NULL
                """;
        if (includePrior) {
            sources += """
                     UNION ALL
                    SELECT n.user_id, n.room_name, 0 FROM incident_notices n WHERE n.incident_id = :id
                    """;
        }
        return selectRecipients(sources, incident, scope, now);
    }

    void deliver(UUID incident, UUID update, List<Recipient> recipients, Instant time) {
        if (recipients.isEmpty()) {
            return;
        }
        // A single INSERT couples every recipient to the same publication transaction.
        jdbc.update("""
                INSERT INTO incident_notices(id, incident_id, update_id, user_id, channel, status, room_name,
                    attempts, created_at, inbox_created_at, sent_at)
                SELECT NEWID(), :incident, :update, recipient.user_id, 'IN_APP', 'SENT', recipient.room_name, 1, :at, :localAt, :at
                FROM OPENJSON(:recipients) WITH (user_id UNIQUEIDENTIFIER '$.userId', room_name NVARCHAR(200) '$.roomName') recipient
                """, params("incident", incident, "update", update, "at", time, "localAt", localTime(time), "recipients", store.encode(recipients)));
    }

    Set<UUID> currentAreaNodes(UUID user, BuildingTree tree, Instant now) {
        return jdbc.query("SELECT DISTINCT a.room_node_id FROM room_assignments a WHERE a.user_id = :viewer AND " + CURRENT_STAY,
                        params("viewer", user, "localNow", localTime(now)), (rs, row) -> uuid(rs, "room_node_id"))
                .stream().flatMap(node -> tree.lineage(node).stream()).collect(Collectors.toSet());
    }

    private List<Recipient> selectRecipients(String sources, UUID id, Collection<UUID> scope, Instant now) {
        return jdbc.query("SELECT u.id, MIN(a.room_name) AS room_name, MAX(a.affected) AS affected FROM (" + sources + ") a"
                        + " JOIN users u ON u.id = a.user_id WHERE " + ELIGIBLE + " GROUP BY u.id",
                params("id", id, "roomScope", store.encode(scope), "localNow", localTime(now)),
                (rs, row) -> new Recipient(uuid(rs, "id"), rs.getString("room_name"), rs.getBoolean("affected")));
    }

    private static LocalDateTime localTime(Instant now) {
        return LocalDateTime.ofInstant(now, ZoneId.systemDefault());
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Recipient(UUID userId, String roomName, boolean affected) {}
}
