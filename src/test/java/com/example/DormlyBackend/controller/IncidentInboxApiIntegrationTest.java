package com.example.DormlyBackend.controller;

import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.support.IncidentApiTestSupport;
import com.example.DormlyBackend.support.IncidentWorld;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.*;

class IncidentInboxApiIntegrationTest extends IncidentApiTestSupport {
    private static final String OPS = "/api/incidents/{id}";
    private static final String INBOX = "/api/users/me/notifications";

    @Autowired private JdbcTemplate jdbc;

    @Test
    void onlyActiveStudentResidentsInCurrentAssignmentsReceiveTheOpening() throws Exception {
        IncidentWorld w = world();
        LocalDateTime localNow = LocalDateTime.ofInstant(now, ZoneId.systemDefault());
        User movedOut = fixtures.user("Moved out", "USER");
        User future = fixtures.user("Future resident", "USER");
        User locked = fixtures.user("Locked resident", "USER");
        User managerStudent = fixtures.user("Manager resident", "MANAGER", "USER");
        fixtures.stay(movedOut, w.a301(), localNow.minusDays(1), localNow);
        fixtures.stay(future, w.a301(), localNow.plusSeconds(1), null);
        fixtures.stay(locked, w.a302(), localNow, null);
        fixtures.stay(managerStudent, w.a302(), localNow, null);
        fixtures.deactivate(locked);
        fixtures.stay(w.residentA301(), w.a302(), localNow, null);

        JsonNode preview = ok(postJson(w.staff(), null, Map.of("areaNodeIds", ids(w.floor3(), w.a301())),
                "/api/incidents/recipient-preview"));
        assertEquals(2, preview.path("roomCount").asInt());
        assertEquals(2, preview.path("recipientCount").asInt());
        assertEquals(1, preview.path("areas").size());
        JsonNode opened = create(w.staff(), createBody(w.staff(), w.floor3()));
        assertEquals(2, opened.path("lastRecipientCount").asInt());

        String incident = opened.path("id").asText();
        assertEquals(Set.of(w.residentA301().getId().toString(), w.residentA302().getId().toString()),
                StreamSupport.stream(ok(fetch(w.staff(), OPS + "/deliveries", incident)).path("content").spliterator(), false)
                        .map(row -> row.path("userId").asText()).collect(Collectors.toSet()));
        JsonNode residentNotice = findNotice(w.residentA301(), incident, "OPENED");
        assertEquals("INCIDENT", residentNotice.path("type").asText());
        assertTrue(residentNotice.has("readAt") && residentNotice.get("readAt").isNull());
        assertEquals("INVESTIGATING", residentNotice.path("status").asText());
        assertEquals(1, ok(fetch(w.residentA301(), INBOX + "/unread-count")).path("count").asLong());
        String notice = residentNotice.path("id").asText();
        refused(postJson(w.residentA302(), null, null, INBOX + "/{notice}/read", notice), 403, "ICD-002");
        String firstRead = ok(postJson(w.residentA301(), null, null, INBOX + "/{notice}/read", notice)).path("readAt").asText();
        advance(Duration.ofMinutes(1));
        assertEquals(firstRead, ok(postJson(w.residentA301(), null, null, INBOX + "/{notice}/read", notice))
                .path("readAt").asText());
        assertEquals(0, ok(fetch(w.residentA301(), INBOX + "/unread-count")).path("count").asLong());
        assertEquals(0, ok(fetch(w.residentA301(), INBOX + "?unreadOnly=true")).path("totalElements").asLong());
    }

    @Test
    void existingGeneralNoticesAndIncidentsShareOneOrderedInbox() throws Exception {
        IncidentWorld w = world();
        User viewer = w.residentA301();
        String notice = newKey();
        String dispatch = newKey();
        LocalDateTime sentAt = LocalDateTime.ofInstant(now.minusSeconds(60), ZoneId.systemDefault());
        jdbc.update("""
                INSERT INTO notification_log(event_id, recipient, recipient_user_id, dispatch_id, channel,
                    subject, message, status, source_service, retry_count, created_at)
                VALUES (?, ?, ?, ?, 'EMAIL', 'Staff notice', 'A general notice.', 'FAILED', 'test', 0, ?),
                       (?, ?, ?, ?, 'WEBSOCKET', 'Staff notice', 'A general notice.', 'SUCCESS', 'test', 0, ?)
                """, notice, viewer.getEmail(), viewer.getId().toString(), dispatch, sentAt,
                newKey(), viewer.getId().toString(), viewer.getId().toString(), dispatch, sentAt);
        create(w.staff(), createBody(w.staff(), w.floor3()));
        var first = ok(fetch(viewer, INBOX + "?size=1"));
        var second = ok(fetch(viewer, INBOX + "?size=1&page=1"));
        assertEquals(2, first.path("totalElements").asLong());
        assertEquals("INCIDENT", first.path("content").get(0).path("type").asText());
        assertEquals("GENERAL", second.path("content").get(0).path("type").asText());
        assertEquals(notice, second.path("content").get(0).path("id").asText());
        assertEquals(1, ok(fetch(viewer, INBOX + "?unreadOnly=true")).path("totalElements").asLong());
        refused(postJson(viewer, null, null, INBOX + "/{notice}/read", notice), 404, "ICD-003");
    }

    private JsonNode findNotice(User user, String incident, String kind) throws Exception {
        for (JsonNode row : ok(fetch(user, INBOX)).path("content")) {
            if (incident.equals(row.path("incidentId").asText()) && kind.equals(row.path("kind").asText())) {
                return row;
            }
        }
        throw new AssertionError("Missing notice for " + incident + " and " + kind);
    }
}
