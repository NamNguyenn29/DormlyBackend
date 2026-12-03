package com.example.DormlyBackend.controller;

import com.example.DormlyBackend.support.IncidentApiTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class IncidentMetricsApiIntegrationTest extends IncidentApiTestSupport {
    @Test
    void managersSeeAggregatesAndOperatorsCanReconcileTheUnderlyingPromises() throws Exception {
        var w = world();
        String start = now.minusSeconds(1).toString();
        var opening = createBody(w.staff(), w.floor3());
        opening.put("nextUpdateDueAt", now.plusSeconds(60).toString());
        String id = create(w.staff(), opening).path("id").asText();
        advance(Duration.ofSeconds(30));
        ok(postJson(w.staff(), newKey(), Map.of("expectedVersion", 1, "visibility", "PUBLIC",
                "message", "The technician found the faulty valve.", "nextUpdateDueAt", now.plusSeconds(20)),
                "/api/incidents/{id}/updates", id));
        advance(Duration.ofSeconds(30));
        ok(postJson(w.staff(), newKey(), Map.of("expectedVersion", 2, "targetStatus", "RESTORED",
                "message", "The technician replaced the faulty valve."), "/api/incidents/{id}/status", id));
        String cancelled = create(w.staff(), createBody(w.staff(), w.floor3())).path("id").asText();
        ok(postJson(w.staff(), newKey(), Map.of("expectedVersion", 1, "targetStatus", "CANCELLED",
                "message", "This duplicate report was cancelled."), "/api/incidents/{id}/status", cancelled));

        String query = "?from=" + start + "&to=" + now.plusSeconds(1) + "&areaNodeId=" + w.floor3().getId();
        JsonNode aggregate = ok(fetch(w.manager(), "/api/incidents/metrics" + query));
        assertEquals(2, aggregate.path("incidentCount").asInt());
        assertEquals(1, aggregate.path("cancelledCount").asInt());
        assertEquals(600, aggregate.path("firstNotice").path("medianSeconds").asInt());
        assertEquals(0, aggregate.path("createdToFirstNotice").path("medianSeconds").asInt(-1));
        assertEquals(1, aggregate.path("firstNotice").path("sampleCount").asInt());
        assertEquals(660, aggregate.path("restore").path("medianSeconds").asInt());
        assertTrue(aggregate.path("firstTicketToNotice").get("medianSeconds").isNull());
        assertEquals(1, aggregate.path("updatePromises").path("met").asInt());
        assertEquals(1, aggregate.path("updatePromises").path("missed").asInt());
        assertEquals(0.5, aggregate.path("updatePromises").path("rate").asDouble());
        assertEquals(2, aggregate.path("updatePromises").path("eligibleCount").asInt());
        assertEquals(2, aggregate.path("notifiedResidentCount").asInt());
        assertEquals(2, aggregate.path("affectedResidentCount").asInt());
        assertEquals(1, aggregate.path("affectedResidentSampleCount").asInt());
        assertEquals(0, aggregate.path("readResidentCount").asInt(-1));
        assertEquals(6, aggregate.path("notices").get(0).path("count").asInt());
        assertEquals(403, fetch(w.manager(), "/api/incidents/metrics/records" + query).status());
        assertEquals(403, fetch(w.residentA301(), "/api/incidents/metrics" + query).status());
        assertEquals(401, fetch(null, "/api/incidents/metrics" + query).status());
        JsonNode records = ok(fetch(w.staff(), "/api/incidents/metrics/records" + query + "&metric=UPDATE_PROMISES"));
        assertEquals(3, records.path("totalElements").asInt());
        assertTrue(records.path("content").findValuesAsText("reason").contains("CANCELLED"));
        assertTrue(records.path("content").findValuesAsText("reason").contains("MET"));
        assertTrue(records.path("content").findValuesAsText("reason").contains("LATE_UPDATE"));
    }
}
