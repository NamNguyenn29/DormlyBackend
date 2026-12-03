package com.example.DormlyBackend.controller;

import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.support.ApiResult;
import com.example.DormlyBackend.support.IncidentApiTestSupport;
import com.example.DormlyBackend.support.IncidentWorld;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Creating and reading incidents (spec cases T01, T03). */
class IncidentCreationApiIntegrationTest extends IncidentApiTestSupport {

    @Test
    void staffCreatesAnIncidentThatStartsInvestigatingWithAnOpeningUpdate() throws Exception {
        IncidentWorld world = world();

        JsonNode detail = create(world.staff(), createBody(world.admin(), world.floor3()));

        assertTrue(detail.path("code").asText().matches("SC-\\d{6,}"), detail.toString());
        assertEquals("INVESTIGATING", detail.path("status").asText());
        assertEquals("WATER", detail.path("type").asText());
        assertEquals("HIGH", detail.path("severity").asText());
        assertEquals(1, detail.path("version").asLong());
        assertEquals(world.admin().getId().toString(), detail.path("owner").path("id").asText());
        assertEquals("Admin One", detail.path("owner").path("fullName").asText());
        assertFalse(detail.path("needsReassignment").asBoolean());
        assertFalse(detail.path("updateOverdue").asBoolean());
        assertEquals("[\"Building A\",\"Floor 3\"]", detail.path("areas").get(0).path("path").toString());
        assertTrue(detail.has("estimatedRestoreAt") && detail.get("estimatedRestoreAt").isNull(), detail.toString());
        assertTrue(detail.has("restoredAt") && detail.get("restoredAt").isNull(), detail.toString());
        assertFalse(detail.path("replayed").asBoolean());

        JsonNode updates = ok(fetch(world.staff(), "/api/incidents/{id}/updates", detail.path("id").asText()));
        assertEquals(1, updates.path("totalElements").asInt());
        JsonNode opened = updates.path("content").get(0);
        assertEquals("OPENED", opened.path("kind").asText());
        assertEquals("PUBLIC", opened.path("visibility").asText());
        assertEquals(1, opened.path("sequence").asInt());
        assertEquals("INVESTIGATING", opened.path("toStatus").asText());
        assertEquals("Water supply is interrupted, we are checking.", opened.path("message").asText());
        assertEquals("Staff One", opened.path("actor").path("fullName").asText());
        assertEquals(now.toString(), opened.path("occurredAt").asText());
    }

    @Test
    void aSelectedFloorInsideASelectedBuildingIsDropped() throws Exception {
        IncidentWorld world = world();

        JsonNode detail = create(world.staff(), createBody(world.staff(), world.floor3(), world.buildingA(), world.b101()));

        List<String> names = new ArrayList<>();
        detail.path("areas").forEach(area -> names.add(area.path("name").asText()));
        assertEquals(List.of("B101", "Building A"), names.stream().sorted().toList());
    }

    @Test
    void invalidInputIsRefusedAndWritesNothing() throws Exception {
        IncidentWorld world = world();
        Map<String, Object> missingTitle = createBody(world.staff(), world.floor3());
        missingTitle.remove("title");
        Map<String, Object> shortMessage = createBody(world.staff(), world.floor3());
        shortMessage.put("message", "  short  ");
        Map<String, Object> noArea = createBody(world.staff());
        Map<String, Object> futureDetection = createBody(world.staff(), world.floor3());
        futureDetection.put("detectedAt", now.plus(Duration.ofMinutes(1)).toString());
        Map<String, Object> pastNextUpdate = createBody(world.staff(), world.floor3());
        pastNextUpdate.put("nextUpdateDueAt", now.toString());
        Map<String, Object> pastEstimate = createBody(world.staff(), world.floor3());
        pastEstimate.put("estimatedRestoreAt", now.minusSeconds(1).toString());
        Map<String, Object> studentOwner = createBody(world.residentA301(), world.floor3());
        User retired = fixtures.user("Retired Staff", "STAFF");
        fixtures.deactivate(retired);
        Map<String, Object> inactiveOwner = createBody(retired, world.floor3());

        for (Map<String, Object> body : List.of(missingTitle, shortMessage, noArea, futureDetection,
                pastNextUpdate, pastEstimate, studentOwner, inactiveOwner)) {
            refused(postJson(world.staff(), newKey(), body, "/api/incidents"), 400, "ICD-001");
        }
        refused(postJson(world.staff(), null, createBody(world.staff(), world.floor3()), "/api/incidents"), 400, "ICD-001");
        Map<String, Object> unknownArea = createBody(world.staff(), world.floor3());
        unknownArea.put("areaNodeIds", List.of(java.util.UUID.randomUUID()));
        refused(postJson(world.staff(), newKey(), unknownArea, "/api/incidents"), 404, "ICD-003");

        assertEquals(0, ok(fetch(world.staff(), "/api/incidents?areaNodeId={id}", world.floor3().getId()))
                .path("totalElements").asInt());
    }

    @Test
    void repeatingACreationWithTheSameKeyReturnsTheFirstIncident() throws Exception {
        IncidentWorld world = world();
        String key = newKey();
        Map<String, Object> body = createBody(world.staff(), world.floor3());

        JsonNode first = ok(postJson(world.staff(), key, body, "/api/incidents"));
        JsonNode second = ok(postJson(world.staff(), key, body, "/api/incidents"));

        assertEquals(first.path("id").asText(), second.path("id").asText());
        assertTrue(second.path("replayed").asBoolean());
        body.put("title", "A different title");
        refused(postJson(world.staff(), key, body, "/api/incidents"), 409, "ICD-007");
        assertEquals(1, ok(fetch(world.staff(), "/api/incidents?areaNodeId={id}", world.floor3().getId()))
                .path("totalElements").asInt());
    }

    @Test
    void parallelCreationsWithOneKeyProduceOneIncident() throws Exception {
        IncidentWorld world = world();
        String key = newKey();
        Map<String, Object> body = createBody(world.staff(), world.floor3());
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<CompletableFuture<ApiResult>> calls = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                calls.add(CompletableFuture.supplyAsync(() -> {
                    try {
                        start.await();
                        return postJson(world.staff(), key, body, "/api/incidents");
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                }, pool));
            }
            start.countDown();

            List<String> created = calls.stream().map(call -> ok(call.join()).path("id").asText()).distinct().toList();

            assertEquals(1, created.size());
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, ok(fetch(world.staff(), "/api/incidents?areaNodeId={id}", world.floor3().getId()))
                .path("totalElements").asInt());
    }

    @Test
    void listCanBeFilteredAndPutsOverdueOpenIncidentsFirst() throws Exception {
        IncidentWorld world = world();
        Map<String, Object> later = createBody(world.staff(), world.floor3());
        later.put("nextUpdateDueAt", now.plus(Duration.ofHours(8)).toString());
        String laterId = create(world.staff(), later).path("id").asText();
        Map<String, Object> soon = createBody(world.admin(), world.a201());
        soon.put("type", "WIFI");
        soon.put("nextUpdateDueAt", now.plus(Duration.ofHours(1)).toString());
        String soonId = create(world.staff(), soon).path("id").asText();
        advance(Duration.ofHours(2));

        JsonNode inBuilding = ok(fetch(world.admin(), "/api/incidents?areaNodeId={id}", world.buildingA().getId()));

        assertEquals(2, inBuilding.path("totalElements").asInt());
        assertEquals(soonId, inBuilding.path("content").get(0).path("id").asText());
        assertTrue(inBuilding.path("content").get(0).path("updateOverdue").asBoolean());
        assertEquals(laterId, inBuilding.path("content").get(1).path("id").asText());
        String scoped = "/api/incidents?areaNodeId=" + world.buildingA().getId();
        assertEquals(soonId, ok(fetch(world.admin(), scoped + "&updateOverdue=true")).path("content").get(0).path("id").asText());
        assertEquals(laterId, ok(fetch(world.admin(), scoped + "&updateOverdue=false")).path("content").get(0).path("id").asText());
        assertEquals(1, ok(fetch(world.admin(), scoped + "&type=WIFI")).path("totalElements").asInt());
        assertEquals(1, ok(fetch(world.admin(), scoped + "&ownerId=" + world.admin().getId())).path("totalElements").asInt());
        assertEquals(2, ok(fetch(world.admin(), scoped + "&status=INVESTIGATING&status=RESTORED")).path("totalElements").asInt());
        assertEquals(0, ok(fetch(world.admin(), scoped + "&status=RESTORED")).path("totalElements").asInt());
        assertEquals(1, ok(fetch(world.admin(), scoped + "&size=1&page=1")).path("content").size());
        refused(fetch(world.admin(), scoped + "&size=101"), 400, "ICD-001");
        refused(fetch(world.admin(), "/api/incidents/{id}", java.util.UUID.randomUUID()), 404, "ICD-003");
    }

    @Test
    void ownerCandidatesAreActiveAdminsAndStaffWithNamesOnly() throws Exception {
        IncidentWorld world = world();
        User retired = fixtures.user("Retired Staff", "STAFF");
        fixtures.deactivate(retired);

        JsonNode candidates = ok(fetch(world.staff(), "/api/incidents/owner-candidates"));

        List<String> ids = new ArrayList<>();
        candidates.forEach(candidate -> {
            ids.add(candidate.path("id").asText());
            assertEquals(2, candidate.size(), candidate.toString());
        });
        assertTrue(ids.contains(world.staff().getId().toString()));
        assertTrue(ids.contains(world.admin().getId().toString()));
        assertFalse(ids.contains(retired.getId().toString()));
        assertFalse(ids.contains(world.manager().getId().toString()));
        assertFalse(ids.contains(world.residentA301().getId().toString()));
    }

    @Test
    void onlyAdminsAndStaffReachTheOperatorEndpoints() throws Exception {
        IncidentWorld world = world();
        String id = create(world.staff(), createBody(world.staff(), world.floor3())).path("id").asText();
        String[] reads = {"/api/incidents", "/api/incidents/" + id, "/api/incidents/" + id + "/updates",
                "/api/incidents/owner-candidates"};

        for (String path : reads) {
            assertEquals(200, fetch(world.admin(), path).status(), path);
            assertEquals(403, fetch(world.manager(), path).status(), path);
            assertEquals(403, fetch(world.residentA301(), path).status(), path);
            assertEquals(401, fetch(null, path).status(), path);
        }
        Map<String, Object> body = createBody(world.staff(), world.floor3());
        assertEquals(403, postJson(world.manager(), newKey(), body, "/api/incidents").status());
        assertEquals(403, postJson(world.residentA301(), newKey(), body, "/api/incidents").status());
        assertEquals(401, postJson(null, newKey(), body, "/api/incidents").status());
    }
}
