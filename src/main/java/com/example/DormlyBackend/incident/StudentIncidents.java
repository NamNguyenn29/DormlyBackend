package com.example.DormlyBackend.incident;

import com.example.DormlyBackend.service.BuildingNodeService;
import com.example.DormlyBackend.service.BuildingTree;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.example.DormlyBackend.incident.IncidentApi.*;
import static com.example.DormlyBackend.incident.IncidentStore.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
class StudentIncidents {
    private final IncidentStore store;
    private final IncidentAudience audience;
    private final IncidentLinks links;
    private final BuildingNodeService buildings;
    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;

    public Page<MySummary> list(UUID viewer, StudentState state, PageRequest page) {
        Instant now = clock.instant();
        BuildingTree tree = buildings.hierarchy();
        Set<UUID> currentAreas = audience.currentAreaNodes(viewer, tree, now);
        var args = params("viewer", viewer);
        var conditions = new ArrayList<>(List.of(IncidentAccessPolicy.relatedSql(areaPredicate(currentAreas, args))));
        if (state != null) {
            conditions.add(state == StudentState.ACTIVE ? ACTIVE : "NOT (" + ACTIVE + ")");
        }
        return store.page("i.*", "FROM incidents i", conditions, "i.created_at DESC, i.id", args, page, IncidentStore::readIncident)
                .map(i -> {
                    List<Area> areas = store.areas(i.id(), tree);
                    return new MySummary(i.id(), i.code(), i.type(), i.status(), i.title(), areas,
                            i.nextUpdateDueAt(), i.overdue(now), i.estimatedRestoreAt(), affects(areas, currentAreas));
                });
    }

    public MyDetail get(UUID viewer, UUID id) {
        Incident i = store.get(id, false);
        Instant now = clock.instant();
        BuildingTree tree = buildings.hierarchy();
        Set<UUID> currentAreas = audience.currentAreaNodes(viewer, tree, now);
        var args = params("viewer", viewer, "incident", id);
        String predicate = IncidentAccessPolicy.relatedSql(areaPredicate(currentAreas, args));
        boolean related = Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT CASE WHEN " + predicate + " THEN 1 ELSE 0 END FROM incidents i WHERE i.id = :incident",
                args, Boolean.class));
        IncidentAccessPolicy.requireRelated(related);

        List<Area> areas = store.areas(id, tree);
        List<PublicUpdate> updates = jdbc.query("""
                SELECT id, sequence, kind, message, to_status, occurred_at FROM incident_updates
                WHERE incident_id = :id AND visibility = 'PUBLIC' ORDER BY sequence DESC
                """, params("id", id), (rs, row) -> new PublicUpdate(uuid(rs, "id"), rs.getLong("sequence"),
                enumeration(rs, "kind", Kind.class), rs.getString("message"),
                enumeration(rs, "to_status", Status.class), instant(rs, "occurred_at")));
        return new MyDetail(id, i.code(), i.type(), i.severity(), i.status(), i.title(), i.workaround(), areas,
                store.owner(i.ownerId()).person().fullName(), i.createdAt(), i.nextUpdateDueAt(), i.overdue(now),
                i.estimatedRestoreAt(), i.restoredAt(), i.cancelledAt(), affects(areas, currentAreas),
                links.ownTickets(id, viewer), updates);
    }

    private static boolean affects(List<Area> areas, Set<UUID> currentAreas) {
        return areas.stream().map(Area::nodeId).anyMatch(currentAreas::contains);
    }
}
