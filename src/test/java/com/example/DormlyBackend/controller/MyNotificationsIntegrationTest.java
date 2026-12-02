package com.example.DormlyBackend.controller;

import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.repository.*;
import com.example.DormlyBackend.service.notification.NotificationProducer;
import com.example.DormlyBackend.support.InvoiceTestFixtures;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;

import static com.example.DormlyBackend.support.TestAuthentication.asUser;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Notices are created through the real staff send endpoints; only the Kafka producer is replaced so
 * that nothing leaves the test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MyNotificationsIntegrationTest {

    private static final String PATH = "/api/users/me/notifications";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired NodeTypeRepository types;
    @Autowired BuildingNodeRepository buildings;
    @Autowired RoomAssignmentRepository assignments;
    @Autowired InvoiceRepository invoices;
    @MockBean NotificationProducer producer;
    private InvoiceTestFixtures fixtures;
    private User staff;

    @BeforeEach
    void setUp() {
        fixtures = new InvoiceTestFixtures(users, roles, types, buildings, assignments, invoices);
        staff = fixtures.createUser("STAFF");
        when(producer.send(any())).thenReturn(new CompletableFuture<>());
    }

    @Test
    void studentSeesOnlyNoticesAddressedToThem() throws Exception {
        User me = fixtures.createUser("USER");
        User other = fixtures.createUser("USER");
        send(me.getEmail(), "Mine");
        send(other.getEmail(), "Theirs");

        JsonNode page = inbox(me, "");

        assertEquals(1, page.get("totalElements").asInt());
        JsonNode notice = page.get("content").get(0);
        Set<String> fields = new TreeSet<>();
        notice.fieldNames().forEachRemaining(fields::add);
        assertEquals(new TreeSet<>(Set.of("id", "type", "title", "message", "createdAt")), fields);
        assertEquals("GENERAL", notice.get("type").asText());
        assertEquals("Mine", notice.get("title").asText());
        assertEquals("Body of Mine", notice.get("message").asText());
        assertFalse(notice.get("id").asText().isBlank());
        Instant createdAt = Instant.parse(notice.get("createdAt").asText());
        assertTrue(Duration.between(createdAt, Instant.now()).abs().compareTo(Duration.ofMinutes(5)) < 0);
    }

    @Test
    void noticeAddressedByAccountIdOrDifferentLetterCaseArrives() throws Exception {
        User me = fixtures.createUser("USER");
        send(me.getId().toString(), "By id");
        send(me.getEmail().toUpperCase(Locale.ROOT), "By upper case address");

        assertEquals(List.of("By upper case address", "By id"), titles(inbox(me, "")));
    }

    @Test
    void vietnameseTextArrivesUnchanged() throws Exception {
        User me = fixtures.createUser("USER");
        send(me.getEmail(), "Thông báo cắt nước");

        JsonNode notice = inbox(me, "").get("content").get(0);

        assertEquals("Thông báo cắt nước", notice.get("title").asText());
        assertEquals("Body of Thông báo cắt nước", notice.get("message").asText());
    }

    @Test
    void sameNoticeSentOverTwoChannelsAppearsOnce() throws Exception {
        User me = fixtures.createUser("USER");
        mvc.perform(post("/api/notifications/multi").param("channels", "EMAIL", "PUSH").with(asUser(staff))
                        .contentType(MediaType.APPLICATION_JSON).content(payload(me.getEmail(), "Both")))
                .andExpect(status().isAccepted());

        assertEquals(List.of("Both"), titles(inbox(me, "")));
    }

    @Test
    void ownershipFollowsTheAccountNotTheAddress() throws Exception {
        User me = fixtures.createUser("USER");
        String myOldAddress = me.getEmail();
        String unclaimed = "unclaimed-" + UUID.randomUUID() + "@test.com";
        send(myOldAddress, "Kept");
        send(unclaimed, "Never mine");

        me.setEmail(unclaimed);
        users.save(me);
        User newcomer = fixtures.createUser("USER");
        newcomer.setEmail(myOldAddress);
        users.save(newcomer);

        assertEquals(List.of("Kept"), titles(inbox(me, "")));
        assertEquals(List.of(), titles(inbox(newcomer, "")));
    }

    @Test
    void newestFirstWithPagingAndClampedBounds() throws Exception {
        User me = fixtures.createUser("USER");
        send(me.getEmail(), "First");
        send(me.getEmail(), "Second");
        send(me.getEmail(), "Third");

        JsonNode firstPage = inbox(me, "?size=2");
        assertEquals(List.of("Third", "Second"), titles(firstPage));
        assertEquals(3, firstPage.get("totalElements").asInt());
        assertEquals(2, firstPage.get("totalPages").asInt());
        assertEquals(List.of("First"), titles(inbox(me, "?size=2&page=1")));
        assertEquals(20, inbox(me, "").get("size").asInt());
        assertEquals(100, inbox(me, "?size=1000").get("size").asInt());
        assertEquals(1, inbox(me, "?size=0&page=-1").get("size").asInt());
    }

    @Test
    void recipientSentByTheClientIsIgnored() throws Exception {
        User me = fixtures.createUser("USER");
        User other = fixtures.createUser("USER");
        send(other.getEmail(), "Theirs");

        JsonNode page = inbox(me, "?recipient=" + other.getEmail() + "&userId=" + other.getId());

        assertEquals(0, page.get("totalElements").asInt());
    }

    @Test
    void otherRolesCannotUseIt() throws Exception {
        for (String role : new String[]{"ADMIN", "STAFF", "MANAGER", "VISITOR"}) {
            mvc.perform(get(PATH).with(asUser(fixtures.createUser(role)))).andExpect(status().isForbidden());
        }
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
    }

    @Test
    void staffSendLogKeepsItsPreviousFields() throws Exception {
        User me = fixtures.createUser("USER");
        send(me.getEmail(), "Logged");

        String body = mvc.perform(get("/api/notifications/logs").param("recipient", me.getEmail()).with(asUser(staff)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        JsonNode entry = json.readTree(body).get("content").get(0);
        assertFalse(entry.has("recipientUserId"));
        assertFalse(entry.has("dispatchId"));
    }

    private void send(String recipient, String subject) throws Exception {
        mvc.perform(post("/api/notifications").with(asUser(staff))
                        .contentType(MediaType.APPLICATION_JSON).characterEncoding("UTF-8").content(payload(recipient, subject)))
                .andExpect(status().isAccepted());
    }

    private String payload(String recipient, String subject) throws Exception {
        return json.writeValueAsString(Map.of(
                "recipient", recipient, "subject", subject, "message", "Body of " + subject, "channel", "PUSH"));
    }

    private JsonNode inbox(User caller, String query) throws Exception {
        String body = mvc.perform(get(PATH + query).with(asUser(caller))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        return json.readTree(body).path("result");
    }

    private List<String> titles(JsonNode page) {
        List<String> titles = new ArrayList<>();
        page.get("content").forEach(notice -> titles.add(notice.get("title").asText()));
        return titles;
    }
}
