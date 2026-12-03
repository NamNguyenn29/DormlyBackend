package com.example.DormlyBackend.incident;

import com.example.DormlyBackend.exception.code.ErrorCode;
import com.example.DormlyBackend.exception.factory.ExceptionFactory;
import com.example.DormlyBackend.service.BuildingTree;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;

import static com.example.DormlyBackend.incident.IncidentApi.*;

@Repository
@RequiredArgsConstructor
class IncidentStore {
    static final String ACTIVE = "i.status IN ('INVESTIGATING','IN_PROGRESS')";
    static final String OPERATOR_ROLE = """
            EXISTS (SELECT 1 FROM user_roles ur JOIN roles r ON r.id = ur.role_id
                    WHERE ur.user_id = u.id AND UPPER(r.name) IN ('ADMIN','STAFF'))
            """;
    private static final TypeReference<List<Area>> AREAS = new TypeReference<>() {};

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper json;

    String nextCode() {
        Long number = jdbc.getJdbcOperations().queryForObject("SELECT NEXT VALUE FOR incident_code_seq", Long.class);
        return String.format(Locale.ROOT, "SC-%06d", number);
    }

    Incident get(UUID id, boolean lock) {
        return jdbc.query("SELECT i.* FROM incidents i " + (lock ? "WITH (UPDLOCK, ROWLOCK) " : "")
                        + "WHERE i.id = :id", params("id", id), IncidentStore::readIncident)
                .stream().findFirst()
                .orElseThrow(() -> ExceptionFactory.notFound(ErrorCode.INCIDENT_NOT_FOUND, "Incident"));
    }

    void lockOpening(UUID actor) {
        // Creation has no incident row yet. An update lock on the actor
        // serializes their create commands until the receipt is committed.
        boolean active = jdbc.query("""
                SELECT is_active FROM users WITH (UPDLOCK, ROWLOCK) WHERE id = :actor
                """, params("actor", actor), (rs, row) -> rs.getBoolean(1))
                .stream().findFirst().orElse(false);
        if (!active) {
            throw ExceptionFactory.business(ErrorCode.INCIDENT_FORBIDDEN);
        }
    }

    Optional<Receipt> receipt(UUID actor, UUID resource, String keyHash) {
        return jdbc.query("""
                SELECT fingerprint, incident_id FROM incident_command_receipts
                WHERE actor_id = :actor AND resource_id = :resource AND key_hash = :key
                """, params("actor", actor, "resource", resource, "key", keyHash),
                (rs, row) -> new Receipt(rs.getString("fingerprint"), uuid(rs, "incident_id")))
                .stream().findFirst();
    }

    void saveReceipt(UUID actor, UUID resource, String keyHash, String fingerprint, UUID incidentId, Instant now) {
        jdbc.update("""
                INSERT INTO incident_command_receipts(actor_id, resource_id, key_hash, fingerprint, incident_id, created_at)
                VALUES (:actor, :resource, :key, :fingerprint, :id, :now)
                """, params("actor", actor, "resource", resource, "key", keyHash, "fingerprint", fingerprint,
                "id", incidentId, "now", now));
    }

    void insert(Incident i, UUID actor, Instant now) {
        jdbc.update("""
                INSERT INTO incidents(id, code, type, severity, status, title, workaround, owner_id, detected_at,
                    next_update_due_at, estimated_restore_at, restored_at, cancelled_at, version, created_by, created_at, updated_at)
                VALUES (:id, :code, :type, :severity, :status, :title, :workaround, :owner, :detected,
                    :due, :estimate, :restored, :cancelled, :version, :actor, :now, :now)
                """, incidentParams(i).addValue("actor", actor.toString()).addValue("now", utc(now)));
    }

    void update(Incident i, Instant now) {
        jdbc.update("""
                UPDATE incidents SET severity = :severity, status = :status, title = :title, workaround = :workaround,
                    owner_id = :owner, next_update_due_at = :due, estimated_restore_at = :estimate,
                    restored_at = :restored, cancelled_at = :cancelled, version = :version, updated_at = :now
                WHERE id = :id
                """, incidentParams(i).addValue("now", utc(now), Types.TIMESTAMP));
    }

    void replaceAreas(UUID id, List<Area> areas) {
        jdbc.update("DELETE FROM incident_areas WHERE incident_id = :id", params("id", id));
        jdbc.batchUpdate("INSERT INTO incident_areas(incident_id, building_node_id) VALUES (:id, :node)",
                areas.stream().map(area -> params("id", id, "node", area.nodeId())).toArray(MapSqlParameterSource[]::new));
    }

    List<Area> areas(UUID id, BuildingTree tree) {
        return jdbc.query("""
                SELECT a.building_node_id FROM incident_areas a JOIN building_nodes b ON b.id = a.building_node_id
                WHERE a.incident_id = :id ORDER BY b.name, b.id
                """, params("id", id), (rs, row) -> IncidentInput.area(uuid(rs, "building_node_id"), tree));
    }

    void addUpdate(Incident i, UUID updateId, Kind kind, Visibility visibility, String message, Status from, Status to,
                   List<Area> areas, UUID actor, Instant now, int recipients, Integer affectedResidents) {
        jdbc.update("""
                INSERT INTO incident_updates(id, incident_id, sequence, kind, visibility, message, from_status, to_status,
                    status_snapshot, title_snapshot, next_update_due_at, estimated_restore_at, workaround, area_snapshot,
                    actor_id, occurred_at, recipient_count, affected_resident_count)
                VALUES (:update, :id, :version, :kind, :visibility, :message, :fromStatus, :toStatus,
                    :status, :title, :due, :estimate, :workaround, :areas, :actor, :now, :recipients, :affectedResidents)
                """, incidentParams(i).addValues(params("update", updateId, "kind", kind, "visibility", visibility,
                "message", message, "fromStatus", from, "toStatus", to, "areas", encode(areas), "actor", actor,
                "now", now, "recipients", recipients, "affectedResidents", affectedResidents).getValues())
                .addValue("now", utc(now)));
    }

    List<Person> ownerCandidates() {
        return jdbc.query("SELECT u.id, u.full_name FROM users u WHERE u.is_active = 1 AND " + OPERATOR_ROLE
                        + " ORDER BY u.full_name, u.id", params(),
                (rs, row) -> new Person(uuid(rs, "id"), rs.getString("full_name")));
    }

    Owner owner(UUID id) {
        return jdbc.query("SELECT u.id, u.full_name, CASE WHEN u.is_active = 1 AND " + OPERATOR_ROLE
                        + " THEN 1 ELSE 0 END AS eligible FROM users u WHERE u.id = :id", params("id", id),
                (rs, row) -> new Owner(new Person(uuid(rs, "id"), rs.getString("full_name")), rs.getBoolean("eligible")))
                .stream().findFirst().orElse(null);
    }

    int lastRecipientCount(UUID id) {
        return jdbc.query("""
                SELECT TOP (1) recipient_count FROM incident_updates WHERE incident_id = :id AND visibility = 'PUBLIC'
                ORDER BY sequence DESC
                """, params("id", id), (rs, row) -> rs.getInt(1)).stream().findFirst().orElse(0);
    }

    Page<Incident> list(List<Status> statuses, Type type, Set<UUID> scope, UUID owner, Boolean overdue, Instant now,
                        PageRequest page) {
        var args = params("now", now);
        var conditions = new ArrayList<String>();
        if (statuses != null && !statuses.isEmpty()) {
            conditions.add("i.status IN (:statuses)");
            args.addValue("statuses", statuses.stream().map(Enum::name).toList());
        }
        if (type != null) {
            conditions.add("i.type = :type");
            args.addValue("type", type.name());
        }
        if (scope != null) {
            conditions.add(areaPredicate(scope, args));
        }
        if (owner != null) {
            conditions.add("i.owner_id = :owner");
            args.addValue("owner", owner.toString());
        }
        String overduePredicate = "(" + ACTIVE + " AND i.next_update_due_at < :now)";
        if (overdue != null) {
            conditions.add(overdue ? overduePredicate : "NOT " + overduePredicate);
        }
        return page("i.*", "FROM incidents i", conditions, "CASE WHEN " + ACTIVE + " THEN 0 ELSE 1 END, "
                        + "CASE WHEN " + overduePredicate + " THEN 0 ELSE 1 END, "
                        + "i.next_update_due_at, i.created_at DESC, i.id", args, page, IncidentStore::readIncident);
    }

    Page<Update> timeline(UUID id, PageRequest page) {
        return page("u.*, a.full_name", "FROM incident_updates u JOIN users a ON a.id = u.actor_id",
                List.of("u.incident_id = :id"), "u.sequence DESC", params("id", id), page, this::readUpdate);
    }

    <T> Page<T> page(String select, String from, Collection<String> conditions, String order,
                     MapSqlParameterSource args, PageRequest page, RowMapper<T> mapper) {
        String filter = conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
        Long total = jdbc.queryForObject("SELECT COUNT_BIG(*) " + from + filter, args, Long.class);
        if (total == null || total <= page.getOffset()) {
            return new PageImpl<>(List.of(), page, total == null ? 0 : total);
        }
        args.addValue("offset", page.getOffset()).addValue("size", page.getPageSize());
        List<T> rows = jdbc.query("SELECT " + select + " " + from + filter + " ORDER BY " + order
                + " OFFSET :offset ROWS FETCH NEXT :size ROWS ONLY", args, mapper);
        return new PageImpl<>(rows, page, total);
    }

    static String areaPredicate(Set<UUID> scope, MapSqlParameterSource args) {
        // OPENJSON passes a large subtree in one parameter instead of hitting SQL Server's 2,100 parameter limit.
        String nodeIds = scope.stream().map(id -> "\"" + id + "\"").collect(java.util.stream.Collectors.joining(",", "[", "]"));
        args.addValue("scope", nodeIds);
        return """
                EXISTS (SELECT 1 FROM incident_areas ar
                    JOIN OPENJSON(:scope) WITH (node_id UNIQUEIDENTIFIER '$') s ON s.node_id = ar.building_node_id
                    WHERE ar.incident_id = i.id)
                """;
    }

    String encode(Object payload) {
        try {
            return json.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not encode incident data", e);
        }
    }

    private List<Area> decodeAreas(String payload) {
        try {
            return json.readValue(payload, AREAS);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not read incident area snapshot", e);
        }
    }

    private Update readUpdate(ResultSet rs, int row) throws SQLException {
        return new Update(uuid(rs, "id"), rs.getLong("sequence"), enumeration(rs, "kind", Kind.class),
                enumeration(rs, "visibility", Visibility.class), rs.getString("message"),
                enumeration(rs, "from_status", Status.class), enumeration(rs, "to_status", Status.class),
                instant(rs, "next_update_due_at"), instant(rs, "estimated_restore_at"), rs.getString("workaround"),
                decodeAreas(rs.getString("area_snapshot")), new Person(uuid(rs, "actor_id"), rs.getString("full_name")),
                instant(rs, "occurred_at"), rs.getInt("recipient_count"));
    }

    static Incident readIncident(ResultSet rs, int row) throws SQLException {
        return new Incident(uuid(rs, "id"), rs.getString("code"), enumeration(rs, "type", Type.class),
                enumeration(rs, "severity", Severity.class), enumeration(rs, "status", Status.class),
                rs.getString("title"), rs.getString("workaround"), uuid(rs, "owner_id"), instant(rs, "detected_at"),
                instant(rs, "next_update_due_at"), instant(rs, "estimated_restore_at"), instant(rs, "restored_at"),
                instant(rs, "cancelled_at"), rs.getLong("version"), instant(rs, "created_at"));
    }

    static <T extends Enum<T>> T enumeration(ResultSet rs, String name, Class<T> type) throws SQLException {
        String value = rs.getString(name);
        return value == null ? null : Enum.valueOf(type, value);
    }

    static UUID uuid(ResultSet rs, String name) throws SQLException {
        String value = rs.getString(name);
        return value == null ? null : UUID.fromString(value);
    }

    static Instant instant(ResultSet rs, String name) throws SQLException {
        Timestamp time = rs.getTimestamp(name, Calendar.getInstance(TimeZone.getTimeZone("UTC")));
        return time == null ? null : time.toInstant();
    }

    private static LocalDateTime utc(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    static MapSqlParameterSource params(Object... pairs) {
        var result = new MapSqlParameterSource();
        for (int index = 0; index < pairs.length; index += 2) {
            String name = (String) pairs[index];
            Object value = pairs[index + 1];
            if (value instanceof UUID id) {
                result.addValue(name, id.toString(), Types.VARCHAR);
            } else if (value instanceof Enum<?> item) {
                result.addValue(name, item.name(), Types.VARCHAR);
            } else if (value instanceof Instant time) {
                result.addValue(name, utc(time), Types.TIMESTAMP);
            } else if (value instanceof LocalDateTime time) {
                result.addValue(name, time, Types.TIMESTAMP);
            } else {
                result.addValue(name, value);
            }
        }
        return result;
    }

    private static MapSqlParameterSource incidentParams(Incident i) {
        return params("id", i.id(), "code", i.code(), "type", i.type(), "severity", i.severity(), "status", i.status(),
                "title", i.title(), "workaround", i.workaround(), "owner", i.ownerId(), "detected", i.detectedAt(),
                "due", i.nextUpdateDueAt(), "estimate", i.estimatedRestoreAt(), "restored", i.restoredAt(),
                "cancelled", i.cancelledAt(), "version", i.version());
    }

    record Owner(Person person, boolean eligible) {}
    record Receipt(String fingerprint, UUID incidentId) {}
}
