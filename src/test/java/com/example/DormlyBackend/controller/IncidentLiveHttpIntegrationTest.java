package com.example.DormlyBackend.controller;

import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.service.JwtService;
import com.example.DormlyBackend.service.SecurityUserDetails;
import com.example.DormlyBackend.support.ApiResult;
import com.example.DormlyBackend.support.IncidentApiTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class IncidentLiveHttpIntegrationTest extends IncidentApiTestSupport {
    private static final String OPS = "/api/incidents";
    private static final String INCIDENTS = "/api/users/me/incidents";
    private static final String INBOX = "/api/users/me/notifications";
    private static final String TICKETS = "/api/users/me/tickets";

    @LocalServerPort private int port;
    @Autowired private JwtService tokens;
    @Autowired private JdbcTemplate jdbc;

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @Test
    void appliesTheIncidentDemoFlowOverHttpWithRealBearerAuthentication() throws Exception {
        var w = world();
        var resident = w.residentA301();
        var unaffected = w.residentA201();
        String ticket = ok(multipart(resident, TICKETS, roomReport("Water out at my tap"))).path("id").asText();
        String other = ok(multipart(w.residentA302(), TICKETS, roomReport("Other room's private report"))).path("id").asText();

        var incident = ok(post(w.staff(), OPS, newKey(), createBody(w.staff(), w.floor3())));
        String id = incident.path("id").asText();
        String path = OPS + "/" + id;
        assertEquals(2, incident.path("lastRecipientCount").asInt());
        assertEquals(0, ok(get(unaffected, INBOX + "/unread-count")).path("count").asInt());
        assertEquals(1, ok(get(resident, INBOX + "/unread-count")).path("count").asInt());
        assertEquals(id, ok(get(resident, INCIDENTS + "?state=ACTIVE")).path("content").get(0).path("id").asText());

        ok(post(w.admin(), path + "/ticket-links", newKey(), Map.of("ticketIds", List.of(ticket, other))));
        var detail = ok(get(resident, INCIDENTS + "/" + id));
        assertEquals(1, detail.path("myLinkedTickets").size());
        assertFalse(detail.toString().contains(other));
        assertFalse(detail.has("linkedTicketCount"));
        assertEquals(403, get(unaffected, TICKETS + "/" + ticket).status());
        assertEquals(403, get(unaffected, INCIDENTS + "/" + id).status());

        String key = newKey();
        var restore = Map.of("expectedVersion", 1, "targetStatus", "RESTORED", "message", "Water service is restored.");
        ok(post(w.staff(), path + "/status", key, restore));
        assertTrue(ok(post(w.staff(), path + "/status", key, restore)).path("replayed").asBoolean());
        assertEquals(2, ok(get(resident, INBOX + "/unread-count")).path("count").asInt());
        var linkedTicket = ok(get(resident, TICKETS + "/" + ticket));
        assertEquals("OPEN", linkedTicket.path("status").asText());
        assertEquals("RESTORED", linkedTicket.path("linkedIncident").path("status").asText());
        assertTrue(linkedTicket.path("firstResponseAt").isMissingNode() || linkedTicket.path("firstResponseAt").isNull());
        assertEquals("The tap in my room still does not work.",
                ok(multipart(resident, TICKETS + "/" + ticket + "/comments",
                        Map.of("body", "The tap in my room still does not work."))).path("body").asText());
        assertEquals("OPEN", ok(multipart(resident, TICKETS, roomReport("Separate tap repair"))).path("status").asText());
    }

    @Test
    void deliversOneUpdateToTwoThousandRecipientsOverHttp() throws Exception {
        var w = world();
        var room = fixtures.room("Capacity-test room", w.buildingB());
        String marker = "incident-scale-" + newKey();
        var dayAgo = LocalDateTime.ofInstant(now.minus(Duration.ofDays(1)), ZoneId.systemDefault());
        jdbc.update("""
                DECLARE @residents TABLE (id UNIQUEIDENTIFIER);
                INSERT INTO users(id, email, password, full_name, is_active, created_at)
                    OUTPUT inserted.id INTO @residents
                    SELECT TOP (2000) NEWID(), CONCAT(?, NEWID(), '@example.invalid'),
                        'unused-test-value', 'Scale Test Resident', 1, SYSUTCDATETIME()
                    FROM sys.all_objects a CROSS JOIN sys.all_objects b;
                INSERT INTO user_roles(user_id, role_id)
                    SELECT res.id, r.id FROM @residents res CROSS JOIN roles r WHERE UPPER(r.name) = 'USER';
                INSERT INTO room_assignments(id, user_id, room_node_id, start_date, created_at)
                    SELECT NEWID(), id, ?, ?, SYSUTCDATETIME() FROM @residents;
                """, marker, room.getId().toString(), dayAgo);
        try {
            String id = ok(post(w.staff(), OPS, newKey(), createBody(w.staff(), room))).path("id").asText();
            long started = System.nanoTime();
            JsonNode update = ok(post(w.staff(), OPS + "/" + id + "/updates", newKey(),
                    Map.of("expectedVersion", 1, "visibility", "PUBLIC", "message", "Work continues on the water main.",
                            "nextUpdateDueAt", now.plusSeconds(3600))));
            long elapsedMillis = Duration.ofNanos(System.nanoTime() - started).toMillis();
            assertEquals(2000, update.path("lastRecipientCount").asInt());
            assertEquals(4000L, ok(get(w.staff(), OPS + "/" + id + "/deliveries")).path("totalElements").asLong());
            System.out.printf("Incident live HTTP publication for 2,000 recipients took %d ms%n", elapsedMillis);
        } finally {
            jdbc.update("""
                    DELETE n FROM incident_notices n JOIN users u ON u.id = n.user_id WHERE u.email LIKE ?;
                    DELETE a FROM room_assignments a JOIN users u ON u.id = a.user_id WHERE u.email LIKE ?;
                    DELETE r FROM user_roles r JOIN users u ON u.id = r.user_id WHERE u.email LIKE ?;
                    DELETE FROM users WHERE email LIKE ?;
                    """, marker + "%", marker + "%", marker + "%", marker + "%");
        }
    }

    private Map<String, String> roomReport(String title) {
        return Map.of("title", title, "description", "Private details supplied by the resident.", "category", "FACILITY");
    }

    private ApiResult get(User actor, String path) throws Exception {
        return send(request(actor, path).GET().build());
    }

    private ApiResult post(User actor, String path, String key, Object body) throws Exception {
        return send(request(actor, path).header("Content-Type", "application/json").header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build());
    }

    private ApiResult multipart(User actor, String path, Object body) throws Exception {
        String boundary = newKey();
        String data = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"data\"\r\n"
                + "Content-Type: application/json\r\n\r\n" + json.writeValueAsString(body)
                + "\r\n--" + boundary + "--\r\n";
        return send(request(actor, path).header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofString(data)).build());
    }

    private HttpRequest.Builder request(User user, String path) {
        String token = tokens.generateToken(new SecurityUserDetails(user));
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(25))
                .header("Authorization", "Bearer " + token);
    }

    private ApiResult send(HttpRequest request) throws Exception {
        var response = client.send(request, HttpResponse.BodyHandlers.ofString());
        return new ApiResult(response.statusCode(), json.readTree(response.body()));
    }
}
