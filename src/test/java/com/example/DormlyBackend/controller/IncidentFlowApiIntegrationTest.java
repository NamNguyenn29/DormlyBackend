package com.example.DormlyBackend.controller;

import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.entity.ticket.Ticket;
import com.example.DormlyBackend.entity.ticket.TicketComment;
import com.example.DormlyBackend.repository.TicketCommentRepository;
import com.example.DormlyBackend.enums.TicketStatus;
import com.example.DormlyBackend.support.IncidentApiTestSupport;
import com.example.DormlyBackend.support.IncidentWorld;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class IncidentFlowApiIntegrationTest extends IncidentApiTestSupport {
    private static final String OPS = "/api/incidents/{id}";
    private static final String ME = "/api/users/me/incidents";
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TicketCommentRepository comments;

    @Test
    void publicationsAndInboxPreservePrivacyAcrossScopeChangesAndTicketLinks() throws Exception {
        IncidentWorld w = world();
        Ticket own = fixtures.ticket(w.residentA301(), w.a301(), TicketStatus.OPEN, "Personal tap remains broken");
        Ticket other = fixtures.ticket(w.residentB101(), w.b101(), TicketStatus.OPEN, "Private room B report");
        TicketComment internal = new TicketComment();
        internal.setTicket(other);
        internal.setAuthor(w.staff());
        internal.setBody("Internal maintenance diagnosis about room B.");
        internal.setInternal(true);
        comments.save(internal);
        JsonNode opened = create(w.staff(), createBody(w.staff(), w.buildingA()));
        String id = opened.path("id").asText();
        assertEquals(3, opened.path("lastRecipientCount").asInt());
        JsonNode links = ok(postJson(w.staff(), newKey(), Map.of("ticketIds", List.of(own.getId(), other.getId())), OPS + "/ticket-links", id));
        assertEquals(2, links.size());
        assertTrue(links.findValues("outsideArea").stream().anyMatch(JsonNode::asBoolean));
        assertTrue(ok(fetch(w.residentB101(), ME + "/{id}", id)).path("myLinkedTickets").get(0)
                .path("id").asText().equals(other.getId().toString()));
        assertFalse(ok(fetch(w.residentA301(), ME + "/{id}", id)).toString().contains("Private room B report"));
        JsonNode personalIncident = ok(fetch(w.residentA301(), ME + "/{id}", id));
        assertFalse(personalIncident.has("linkedTicketCount"));
        assertFalse(personalIncident.toString().contains(internal.getBody()));
        assertFalse(ok(fetch(w.residentB101(), "/api/users/me/tickets/{id}", other.getId()))
                .toString().contains(internal.getBody()));
        assertEquals(id, ok(fetch(w.residentA301(), "/api/users/me/tickets/{id}", own.getId()))
                .path("linkedIncident").path("id").asText());

        ok(putJson(w.staff(), newKey(), Map.of("expectedVersion", 1, "areaNodeIds", ids(w.floor3()),
                "message", "The disruption is confirmed on floor 3.", "nextUpdateDueAt", now.plusSeconds(7200)),
                OPS + "/areas", id));
        assertEquals(4, recipients(w, id, 2).size());
        JsonNode progress = ok(postJson(w.staff(), newKey(), update(2, "PUBLIC"), OPS + "/updates", id));
        assertEquals(3, progress.path("lastRecipientCount").asInt());
        assertFalse(recipients(w, id, 3).contains(w.residentA201().getId().toString()));
        ok(postJson(w.staff(), newKey(), update(3, "INTERNAL"), OPS + "/updates", id));
        assertTrue(recipients(w, id, 4).isEmpty());

        String key = newKey();
        var restore = Map.of("expectedVersion", 4, "targetStatus", "RESTORED", "message", "Water is back on floor 3.");
        assertEquals(4, ok(postJson(w.staff(), key, restore, OPS + "/status", id)).path("lastRecipientCount").asInt());
        assertTrue(ok(postJson(w.staff(), key, restore, OPS + "/status", id)).path("replayed").asBoolean());
        assertEquals(4, recipients(w, id, 5).size());

        JsonNode former = ok(fetch(w.residentA201(), ME + "/{id}", id));
        assertFalse(former.path("affectsMyRoom").asBoolean());
        assertEquals(4, former.path("updates").size());
        assertFalse(former.path("updates").get(0).has("actor"));
        assertEquals(0, ok(fetch(w.residentA201(), ME + "?state=ACTIVE")).path("totalElements").asInt());
        assertEquals(1, ok(fetch(w.residentA201(), ME + "?state=ENDED")).path("totalElements").asInt());
        User outsider = fixtures.user("Unrelated student", "USER");
        refused(fetch(outsider, ME + "/{id}", id), 403, "ICD-002");
        assertEquals(0, ok(fetch(outsider, ME)).path("totalElements").asInt());
        assertEquals(TicketStatus.OPEN, tickets.findById(own.getId()).orElseThrow().getStatus());
        assertNull(tickets.findById(own.getId()).orElseThrow().getFirstResponseAt());
    }

    @Test
    void linkBatchesAreAtomicAndRacingIncidentsCannotClaimTheSameTicket() throws Exception {
        IncidentWorld w = world();
        String first = create(w.staff(), createBody(w.staff(), w.floor3())).path("id").asText();
        String second = create(w.staff(), createBody(w.staff(), w.floor2())).path("id").asText();
        Ticket ticket = fixtures.ticket(w.residentA301(), w.a301(), TicketStatus.OPEN, "Open individual ticket");
        Ticket rejected = fixtures.ticket(w.residentA301(), w.a301(), TicketStatus.REJECTED, "Rejected individual ticket");
        refused(postJson(w.staff(), newKey(), Map.of("ticketIds", List.of(ticket.getId(), rejected.getId())),
                OPS + "/ticket-links", first), 409, "ICD-006");
        assertEquals(0, ok(fetch(w.staff(), OPS + "/ticket-links", first)).size());

        var one = CompletableFuture.supplyAsync(() -> link(w, first, ticket));
        int two = link(w, second, ticket);
        assertEquals(200, Math.min(one.get(), two));
        assertEquals(409, Math.max(one.get(), two));
        String winner = two == 200 ? second : first;
        String loser = two == 200 ? first : second;
        String key = newKey();
        var reason = Map.of("reason", "Reclassify the individual report.");
        for (int attempt = 0; attempt < 2; attempt++) {
            assertEquals(0, ok(postJson(w.staff(), key, reason, OPS + "/ticket-links/{ticket}/unlink",
                    winner, ticket.getId())).size());
        }
        assertEquals(200, link(w, loser, ticket));
        assertEquals(1, ok(fetch(w.staff(), OPS, loser)).path("version").asLong());
    }

    @Test
    void aFailedNoticeInsertRollsBackTheUpdateAndItsReceipt() throws Exception {
        IncidentWorld w = world();
        String id = create(w.staff(), createBody(w.staff(), w.floor3())).path("id").asText();
        String key = newKey();
        jdbc.execute("""
                CREATE TRIGGER incident_test_reject_notice ON incident_notices AFTER INSERT AS
                BEGIN
                    IF EXISTS (SELECT 1 FROM inserted n JOIN incident_updates u ON u.id = n.update_id
                              WHERE u.message = 'Reject this publication in the test trigger.')
                        THROW 50001, 'Test-only notice failure', 1;
                END
                """);
        var update = update(1, "PUBLIC");
        update.put("message", "Reject this publication in the test trigger.");
        try {
            assertEquals(500, postJson(w.staff(), key, update, OPS + "/updates", id).status());
            assertEquals(1, ok(fetch(w.staff(), OPS, id)).path("version").asLong());
            assertEquals(1, ok(fetch(w.staff(), OPS + "/updates", id)).path("totalElements").asLong());
            assertTrue(recipients(w, id, 2).isEmpty());
        } finally {
            jdbc.execute("DROP TRIGGER incident_test_reject_notice");
        }
        assertFalse(ok(postJson(w.staff(), key, update, OPS + "/updates", id)).path("replayed").asBoolean());
        assertEquals(2, recipients(w, id, 2).size());
    }

    @Test
    void simultaneousRetriesDeliverOneNoticePerResident() throws Exception {
        var w = world();
        String id = create(w.staff(), createBody(w.staff(), w.floor3())).path("id").asText();
        String key = newKey();
        var body = update(1, "PUBLIC");
        var one = CompletableFuture.supplyAsync(() -> {
            try {
                return ok(postJson(w.staff(), key, body, OPS + "/updates", id));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        var two = ok(postJson(w.staff(), key, body, OPS + "/updates", id));
        assertNotEquals(one.get().path("replayed").asBoolean(), two.path("replayed").asBoolean());
        assertEquals(2, recipients(w, id, 2).size());
        assertEquals(4, ok(fetch(w.staff(), OPS + "/deliveries", id)).path("totalElements").asInt());
    }

    private int link(IncidentWorld w, String id, Ticket ticket) {
        try {
            return postJson(w.staff(), newKey(), Map.of("ticketIds", List.of(ticket.getId())), OPS + "/ticket-links", id).status();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private Map<String, Object> update(int version, String visibility) {
        return new java.util.HashMap<>(Map.of("expectedVersion", version, "visibility", visibility,
                "message", "Technicians are working on the valve.", "nextUpdateDueAt", now.plusSeconds(3600)));
    }

    private Set<String> recipients(IncidentWorld w, String incident, long sequence) throws Exception {
        var ids = new HashSet<String>();
        var page = ok(fetch(w.staff(), OPS + "/deliveries", incident));
        for (JsonNode row : page.path("content")) {
            assertFalse(row.has("readAt"));
            if (row.path("updateSequence").asLong() == sequence) {
                ids.add(row.path("userId").asText());
            }
        }
        return ids;
    }

}
