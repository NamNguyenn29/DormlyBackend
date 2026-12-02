package com.example.DormlyBackend.incident;

import com.example.DormlyBackend.entity.ticket.Ticket;
import com.example.DormlyBackend.enums.TicketPriority;
import com.example.DormlyBackend.enums.TicketStatus;
import com.example.DormlyBackend.exception.code.ErrorCode;
import com.example.DormlyBackend.exception.factory.ExceptionFactory;
import com.example.DormlyBackend.service.BuildingNodeService;
import com.example.DormlyBackend.util.CommandFingerprint;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.example.DormlyBackend.incident.IncidentApi.Area;
import static com.example.DormlyBackend.incident.IncidentApi.Status;
import static com.example.DormlyBackend.incident.IncidentInput.ids;
import static com.example.DormlyBackend.incident.IncidentInput.text;
import static com.example.DormlyBackend.incident.IncidentStore.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class IncidentLinks {
    private final NamedParameterJdbcTemplate jdbc;
    private final IncidentStore store;
    private final BuildingNodeService buildings;
    private final Clock clock;

    public record LinkRequest(List<UUID> ticketIds) {}
    public record UnlinkRequest(String reason) {}

    public record Link(UUID ticketId, String code, String title, TicketStatus status, TicketPriority priority,
                       String reporterName, String roomName, boolean outsideArea, UUID linkedBy, Instant linkedAt) {}

    public record LinkedIncident(UUID id, String code, String title, Status status, Instant nextUpdateDueAt,
                                 Instant estimatedRestoreAt) {}

    public record OwnTicket(UUID id, String code, TicketStatus status) {}

    public List<Link> list(UUID id) {
        store.get(id, false);
        return currentLinks(id);
    }

    @Transactional
    public List<Link> link(UUID actor, UUID id, String key, LinkRequest request) {
        String keyHash = IncidentService.hashKey(key);
        List<UUID> selected = ids(request.ticketIds(), "ticketIds");
        String fingerprint = CommandFingerprint.sha256("LINK\n" + store.encode(selected));
        Incident incident = store.get(id, true);
        if (isReplay(actor, id, keyHash, fingerprint)) {
            return currentLinks(id);
        }
        if (incident.status() == Status.CANCELLED) {
            throw ExceptionFactory.business(ErrorCode.INCIDENT_STATE_CONFLICT, "Cancelled incidents cannot accept tickets");
        }

        Instant now = clock.instant();
        // Lock ticket rows in a common order, also serializing with the ticket's own mutations.
        for (UUID ticket : selected) {
            LockedTicket row = lockTicket(ticket);
            if (row.status() == TicketStatus.REJECTED) {
                throw ExceptionFactory.business(ErrorCode.INCIDENT_LINK_CONFLICT, row.code());
            }
            Optional<UUID> existing = currentIncident(ticket);
            if (existing.isPresent()) {
                if (!existing.get().equals(id)) {
                    throw ExceptionFactory.business(ErrorCode.INCIDENT_LINK_CONFLICT, row.code());
                }
                continue;
            }
            jdbc.update("""
                    INSERT INTO incident_ticket_links(id, incident_id, ticket_id, linked_by, linked_at)
                    VALUES (NEWID(), :id, :ticket, :actor, :at)
                    """, params("id", id, "ticket", ticket, "actor", actor, "at", now));
        }
        store.saveReceipt(actor, id, keyHash, fingerprint, id, now);
        return currentLinks(id);
    }

    @Transactional
    public List<Link> unlink(UUID actor, UUID id, UUID ticket, String key, UnlinkRequest request) {
        String keyHash = IncidentService.hashKey(key);
        String fingerprint = CommandFingerprint.sha256("UNLINK\n" + ticket + "\n" + store.encode(request));
        store.get(id, true);
        if (isReplay(actor, id, keyHash, fingerprint)) {
            return currentLinks(id);
        }
        lockTicket(ticket);
        Instant now = clock.instant();
        int updated = jdbc.update("""
                UPDATE incident_ticket_links SET unlinked_at = :at, unlinked_by = :actor, unlink_reason = :reason
                WHERE incident_id = :id AND ticket_id = :ticket AND unlinked_at IS NULL
                """, params("id", id, "ticket", ticket, "actor", actor, "at", now,
                "reason", text(request.reason(), 10, 4000, "reason")));
        if (updated == 0) {
            throw ExceptionFactory.notFound(ErrorCode.INCIDENT_NOT_FOUND, "Ticket link");
        }
        store.saveReceipt(actor, id, keyHash, fingerprint, id, now);
        return currentLinks(id);
    }

    /** Call only after the ticket's normal detail authorization has passed. */
    public LinkedIncident visibleOnTicket(Ticket ticket, UUID viewer, boolean operator) {
        if (!IncidentAccessPolicy.canSeeLinkedIncident(operator, viewer, ticket.getReporter().getId())) {
            return null;
        }
        return jdbc.query("""
                SELECT i.* FROM incident_ticket_links l JOIN incidents i ON i.id = l.incident_id
                WHERE l.ticket_id = :ticket AND l.unlinked_at IS NULL
                """, params("ticket", ticket.getId()), IncidentStore::readIncident).stream().findFirst()
                .map(i -> new LinkedIncident(i.id(), i.code(), i.title(), i.status(), i.nextUpdateDueAt(), i.estimatedRestoreAt()))
                .orElse(null);
    }

    long count(UUID id) {
        Long count = jdbc.queryForObject("""
                SELECT COUNT_BIG(*) FROM incident_ticket_links WHERE incident_id = :id AND unlinked_at IS NULL
                """, params("id", id), Long.class);
        return count == null ? 0 : count;
    }

    List<OwnTicket> ownTickets(UUID id, UUID viewer) {
        return jdbc.query("""
                SELECT t.id, t.code, t.status FROM incident_ticket_links l JOIN tickets t ON t.id = l.ticket_id
                WHERE l.incident_id = :id AND l.unlinked_at IS NULL AND t.reporter_id = :viewer
                ORDER BY l.linked_at, t.id
                """, params("id", id, "viewer", viewer), (rs, row) -> new OwnTicket(uuid(rs, "id"),
                rs.getString("code"), enumeration(rs, "status", TicketStatus.class)));
    }

    private List<Link> currentLinks(UUID id) {
        var tree = buildings.hierarchy();
        var areaIds = store.areas(id, tree).stream().map(Area::nodeId).toList();
        var scope = tree.subtree(areaIds);
        return jdbc.query("""
                SELECT t.id, t.code, t.title, t.status, t.priority, u.full_name, t.building_node_id, b.name,
                       l.linked_by, l.linked_at
                FROM incident_ticket_links l JOIN tickets t ON t.id = l.ticket_id
                JOIN users u ON u.id = t.reporter_id LEFT JOIN building_nodes b ON b.id = t.building_node_id
                WHERE l.incident_id = :id AND l.unlinked_at IS NULL
                ORDER BY l.linked_at, t.id
                """, params("id", id), (rs, row) -> {
            UUID room = uuid(rs, "building_node_id");
            return new Link(uuid(rs, "id"), rs.getString("code"), rs.getString("title"),
                    enumeration(rs, "status", TicketStatus.class), enumeration(rs, "priority", TicketPriority.class),
                    rs.getString("full_name"), rs.getString("name"), room == null || !scope.contains(room),
                    uuid(rs, "linked_by"), instant(rs, "linked_at"));
        });
    }

    private LockedTicket lockTicket(UUID id) {
        return jdbc.query("SELECT code, status FROM tickets WITH (UPDLOCK, ROWLOCK) WHERE id = :id",
                        params("id", id), (rs, row) -> new LockedTicket(rs.getString("code"),
                                enumeration(rs, "status", TicketStatus.class)))
                .stream().findFirst().orElseThrow(() -> ExceptionFactory.notFound(ErrorCode.INCIDENT_NOT_FOUND, "Ticket"));
    }

    private Optional<UUID> currentIncident(UUID ticket) {
        return jdbc.query("""
                SELECT incident_id FROM incident_ticket_links WHERE ticket_id = :ticket AND unlinked_at IS NULL
                """, params("ticket", ticket), (rs, row) -> uuid(rs, "incident_id")).stream().findFirst();
    }

    private boolean isReplay(UUID actor, UUID id, String keyHash, String fingerprint) {
        return store.receipt(actor, id, keyHash).map(receipt -> IncidentService.checkReceipt(receipt, fingerprint)).isPresent();
    }

    private record LockedTicket(String code, TicketStatus status) {}
}
