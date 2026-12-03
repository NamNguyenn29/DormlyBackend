package com.example.DormlyBackend.support;

import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.entity.building.BuildingNode;
import com.example.DormlyBackend.repository.BuildingNodeRepository;
import com.example.DormlyBackend.repository.NodeTypeRepository;
import com.example.DormlyBackend.repository.RoleRepository;
import com.example.DormlyBackend.repository.RoomAssignmentRepository;
import com.example.DormlyBackend.repository.TicketRepository;
import com.example.DormlyBackend.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Base class for incident API tests: a real application on SQL Server driven through HTTP, with a
 * clock the test moves by hand.
 *
 * <p>{@link #world()} gives every test its own building A (floor 3 with rooms A301 and A302, floor 2
 * with room A201) and building B (room B101), one resident per room, and one account per operating
 * role, so assertions on recipient sets are exact even though the database is shared.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IncidentApiTestSupport {

    @Autowired protected MockMvc mvc;
    @Autowired protected ObjectMapper json;
    @Autowired protected UserRepository users;
    @Autowired protected RoleRepository roles;
    @Autowired protected NodeTypeRepository nodeTypes;
    @Autowired protected BuildingNodeRepository nodes;
    @Autowired protected RoomAssignmentRepository assignments;
    @Autowired protected TicketRepository tickets;
    @MockBean protected Clock clock;

    protected IncidentTestFixtures fixtures;
    protected Instant now;

    @BeforeEach
    void startClockAndFixtures() {
        fixtures = new IncidentTestFixtures(users, roles, nodeTypes, nodes, assignments, tickets);
        now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        when(clock.instant()).thenAnswer(invocation -> now);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    }

    protected void advance(Duration duration) {
        now = now.plus(duration);
    }

    protected IncidentWorld world() {
        BuildingNode buildingA = fixtures.node("Building A", null);
        BuildingNode floor3 = fixtures.node("Floor 3", buildingA);
        BuildingNode floor2 = fixtures.node("Floor 2", buildingA);
        BuildingNode a301 = fixtures.room("A301", floor3);
        BuildingNode a302 = fixtures.room("A302", floor3);
        BuildingNode a201 = fixtures.room("A201", floor2);
        BuildingNode buildingB = fixtures.node("Building B", null);
        BuildingNode b101 = fixtures.room("B101", buildingB);

        User residentA301 = fixtures.user("Resident A301", "USER");
        User residentA302 = fixtures.user("Resident A302", "USER");
        User residentA201 = fixtures.user("Resident A201", "USER");
        User residentB101 = fixtures.user("Resident B101", "USER");
        fixtures.moveIn(residentA301, a301);
        fixtures.moveIn(residentA302, a302);
        fixtures.moveIn(residentA201, a201);
        fixtures.moveIn(residentB101, b101);

        return new IncidentWorld(buildingA, floor3, floor2, a301, a302, a201, buildingB, b101,
                residentA301, residentA302, residentA201, residentB101,
                fixtures.user("Admin One", "ADMIN"), fixtures.user("Staff One", "STAFF"),
                fixtures.user("Manager One", "MANAGER"));
    }

    // --- requests ---

    /** A valid "water is out" creation body for the given areas; tests override single fields. */
    protected Map<String, Object> createBody(User owner, BuildingNode... areas) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "WATER");
        body.put("severity", "HIGH");
        body.put("title", "No water on floor 3");
        body.put("areaNodeIds", ids(areas));
        body.put("ownerId", owner.getId());
        body.put("detectedAt", now.minus(Duration.ofMinutes(10)).toString());
        body.put("message", "Water supply is interrupted, we are checking.");
        body.put("workaround", "Take water from the lobby tank");
        body.put("nextUpdateDueAt", now.plus(Duration.ofHours(2)).toString());
        body.put("estimatedRestoreAt", null);
        return body;
    }

    protected List<UUID> ids(BuildingNode... areas) {
        List<UUID> result = new ArrayList<>();
        for (BuildingNode area : areas) {
            result.add(area.getId());
        }
        return result;
    }

    /** Creates an incident as {@code actor}, asserts 200 and returns its detail. */
    protected JsonNode create(User actor, Map<String, Object> body) throws Exception {
        return ok(send(actor, post("/api/incidents"), newKey(), body));
    }

    protected ApiResult fetch(User actor, String path, Object... variables) throws Exception {
        return perform(actor, get(path, variables));
    }

    protected ApiResult postJson(User actor, String key, Object body, String path, Object... variables) throws Exception {
        return send(actor, post(path, variables), key, body);
    }

    protected ApiResult putJson(User actor, String key, Object body, String path, Object... variables) throws Exception {
        return send(actor, put(path, variables), key, body);
    }

    protected ApiResult patchJson(User actor, String key, Object body, String path, Object... variables) throws Exception {
        return send(actor, patch(path, variables), key, body);
    }

    protected String newKey() {
        return UUID.randomUUID().toString();
    }

    /** Asserts HTTP 200 and returns the {@code result} member. */
    protected JsonNode ok(ApiResult response) {
        assertEquals(200, response.status(), () -> "Unexpected response: " + response.body());
        return response.body().path("result");
    }

    /** Asserts the HTTP status and the machine-readable error code of a refused call. */
    protected void refused(ApiResult response, int status, String errorCode) {
        assertEquals(status, response.status(), () -> "Unexpected response: " + response.body());
        if (errorCode != null) {
            assertEquals(errorCode, response.body().path("errorCode").asText(), () -> "Unexpected response: " + response.body());
        }
    }

    private ApiResult send(User actor, MockHttpServletRequestBuilder request, String key, Object body) throws Exception {
        request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return perform(actor, request);
    }

    private ApiResult perform(User actor, MockHttpServletRequestBuilder request) throws Exception {
        if (actor != null) {
            request.with(IncidentTestFixtures.as(actor));
        }
        var response = mvc.perform(request).andReturn().getResponse();
        String content = response.getContentAsString();
        return new ApiResult(response.getStatus(), content.isBlank() ? json.createObjectNode() : json.readTree(content));
    }
}
