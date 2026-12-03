package com.example.DormlyBackend.controller;

import com.example.DormlyBackend.support.ApiResult;
import com.example.DormlyBackend.support.IncidentApiTestSupport;
import com.example.DormlyBackend.support.IncidentWorld;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class IncidentLifecycleApiIntegrationTest extends IncidentApiTestSupport {
    private static final String INCIDENT = "/api/incidents/{id}";

    @Test
    void transitionsEnforceTheReopenWindowAndKeepHistoricalStates() throws Exception {
        IncidentWorld world = world();
        String id = open(world);
        JsonNode restored = ok(status(world, id, 1, "RESTORED"));
        assertTrue(restored.get("nextUpdateDueAt").isNull());
        assertEquals(now.toString(), restored.path("restoredAt").asText());
        refused(status(world, id, 2, "CANCELLED"), 409, "ICD-005");

        advance(Duration.ofHours(24));
        JsonNode reopened = ok(status(world, id, 2, "IN_PROGRESS"));
        assertTrue(reopened.get("restoredAt").isNull());
        assertEquals("IN_PROGRESS", reopened.path("status").asText());
        assertEquals("REOPENED", ok(fetch(world.staff(), INCIDENT + "/updates", id))
                .path("content").get(0).path("kind").asText());

        ok(status(world, id, 3, "RESTORED"));
        advance(Duration.ofHours(24).plusSeconds(1));
        refused(status(world, id, 4, "IN_PROGRESS"), 409, "ICD-005");
        assertFalse(ok(fetch(world.staff(), INCIDENT, id)).path("allowedActions").toString().contains("REOPEN"));
    }

    @Test
    void publicationReplacesEstimatesAndRejectsMissingOrExpiredDueDates() throws Exception {
        IncidentWorld world = world();
        String id = open(world);
        Map<String, Object> missingDue = update(1, "PUBLIC");
        missingDue.remove("nextUpdateDueAt");
        refused(postJson(world.staff(), newKey(), missingDue, INCIDENT + "/updates", id), 400, "ICD-001");
        Map<String, Object> expiredDue = update(1, "PUBLIC");
        expiredDue.put("nextUpdateDueAt", now.toString());
        refused(postJson(world.staff(), newKey(), expiredDue, INCIDENT + "/updates", id), 400, "ICD-001");

        Map<String, Object> withEstimate = update(1, "PUBLIC");
        withEstimate.put("estimatedRestoreAt", now.plusSeconds(3600).toString());
        ok(postJson(world.staff(), newKey(), withEstimate, INCIDENT + "/updates", id));
        Map<String, Object> clearEstimate = update(2, "PUBLIC");
        clearEstimate.put("estimatedRestoreAt", null);
        assertTrue(ok(postJson(world.staff(), newKey(), clearEstimate, INCIDENT + "/updates", id))
                .get("estimatedRestoreAt").isNull());
        advance(Duration.ofHours(2));
        assertTrue(ok(fetch(world.staff(), INCIDENT, id)).path("updateOverdue").asBoolean());
    }

    @Test
    void internalDetailsAndNotesAdvanceVersionWithoutChangingPublicSchedule() throws Exception {
        IncidentWorld world = world();
        String id = open(world);
        fixtures.deactivate(world.staff());
        assertTrue(ok(fetch(world.admin(), INCIDENT, id)).path("needsReassignment").asBoolean());

        JsonNode details = ok(patchJson(world.admin(), newKey(), Map.of("expectedVersion", 1,
                "ownerId", world.admin().getId(), "severity", "LOW", "reason", "New owner on shift."),
                INCIDENT, id));
        assertFalse(details.path("needsReassignment").asBoolean());
        assertEquals("LOW", details.path("severity").asText());
        JsonNode note = ok(postJson(world.admin(), newKey(), update(2, "INTERNAL"), INCIDENT + "/updates", id));
        assertEquals(3, note.path("version").asInt());
        assertEquals(details.path("nextUpdateDueAt"), note.path("nextUpdateDueAt"));

        JsonNode history = ok(fetch(world.admin(), INCIDENT + "/updates", id)).path("content");
        assertEquals("INTERNAL_NOTE", history.get(0).path("kind").asText());
        assertEquals("DETAILS_CHANGED", history.get(1).path("kind").asText());
        assertEquals("INTERNAL", history.get(1).path("visibility").asText());
    }

    @Test
    void concurrentWritesUseExpectedVersionAndTheWinningKeyCanBeReplayed() throws Exception {
        IncidentWorld world = world();
        String id = open(world);
        String key = newKey();
        CompletableFuture<ApiResult> admin = CompletableFuture.supplyAsync(() -> sendUpdate(world, id, key));
        ApiResult other = postJson(world.staff(), newKey(), update(1, "PUBLIC"), INCIDENT + "/updates", id);
        ApiResult first = admin.get();
        assertEquals(200, Math.min(first.status(), other.status()));
        assertEquals(409, Math.max(first.status(), other.status()));
        if (first.status() == 200) {
            assertTrue(ok(sendUpdate(world, id, key)).path("replayed").asBoolean());
        }
        assertEquals(2, ok(fetch(world.staff(), INCIDENT + "/updates", id)).path("totalElements").asInt());
    }

    private ApiResult sendUpdate(IncidentWorld world, String id, String key) {
        try {
            return postJson(world.admin(), key, update(1, "PUBLIC"), INCIDENT + "/updates", id);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String open(IncidentWorld world) throws Exception {
        return create(world.staff(), createBody(world.staff(), world.floor3())).path("id").asText();
    }

    private ApiResult status(IncidentWorld world, String id, long version, String status) throws Exception {
        return postJson(world.staff(), newKey(), Map.of("expectedVersion", version, "targetStatus", status,
                "message", "The duty technician checked the supply.",
                "nextUpdateDueAt", now.plusSeconds(3600).toString()), INCIDENT + "/status", id);
    }

    Map<String, Object> update(long version, String visibility) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("expectedVersion", version);
        body.put("visibility", visibility);
        body.put("message", "The duty technician checked the supply.");
        body.put("nextUpdateDueAt", now.plusSeconds(3600).toString());
        return body;
    }
}
