package com.example.DormlyBackend.controller;

import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.entity.building.BuildingNode;
import com.example.DormlyBackend.repository.*;
import com.example.DormlyBackend.support.InvoiceTestFixtures;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.*;

import static com.example.DormlyBackend.support.TestAuthentication.asUser;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MyRoommatesIntegrationTest {

    private static final String PATH = "/api/users/me/roommates";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired NodeTypeRepository types;
    @Autowired BuildingNodeRepository buildings;
    @Autowired RoomAssignmentRepository assignments;
    @Autowired InvoiceRepository invoices;
    private InvoiceTestFixtures fixtures;
    private final LocalDateTime lastMonth = LocalDateTime.now().minusDays(30);
    private final LocalDateTime yesterday = LocalDateTime.now().minusDays(1);
    private final LocalDateTime nextMonth = LocalDateTime.now().plusDays(30);

    @BeforeEach
    void setUp() {
        fixtures = new InvoiceTestFixtures(users, roles, types, buildings, assignments, invoices);
    }

    @Test
    void listsOnlyPeopleCurrentlySharingTheRoomByNameAndPhoto() throws Exception {
        BuildingNode room = fixtures.createRoom();
        User me = resident("Me", null);
        fixtures.assign(me, room, lastMonth, null);
        fixtures.assign(resident("Binh", "https://img.example/b.png"), room, lastMonth, null);
        fixtures.assign(resident("An", null), room, lastMonth, nextMonth);
        fixtures.assign(resident("Moved out", null), room, lastMonth, yesterday);
        fixtures.assign(resident("Not arrived", null), room, nextMonth, null);
        fixtures.assign(resident("Next door", null), fixtures.createRoom(), lastMonth, null);

        JsonNode roommates = roommatesOf(me, "");

        assertEquals(json.readTree("""
                [{"fullName":"An","avatar":null},{"fullName":"Binh","avatar":"https://img.example/b.png"}]"""),
                roommates);
    }

    @Test
    void personWithTwoOpenStaysInTheRoomIsListedOnce() throws Exception {
        BuildingNode room = fixtures.createRoom();
        User me = resident("Me", null);
        User twice = resident("Twice", null);
        fixtures.assign(me, room, lastMonth, null);
        fixtures.assign(twice, room, lastMonth, null);
        fixtures.assign(twice, room, yesterday, null);

        assertEquals(1, roommatesOf(me, "").size());
    }

    @Test
    void usesTheMostRecentCurrentStayWhenLegacyStaysOverlap() throws Exception {
        User me = resident("Me", null);
        BuildingNode formerRoom = fixtures.createRoom();
        BuildingNode currentRoom = fixtures.createRoom();
        fixtures.assign(me, formerRoom, lastMonth, null);
        fixtures.assign(me, currentRoom, yesterday, null);
        fixtures.assign(resident("Former roommate", null), formerRoom, lastMonth, null);
        fixtures.assign(resident("Current roommate", null), currentRoom, yesterday, null);

        assertEquals(json.readTree("""
                [{"fullName":"Current roommate","avatar":null}]"""), roommatesOf(me, ""));
    }

    @Test
    void studentWhoMovedOutOrHasNotArrivedSeesNobody() throws Exception {
        BuildingNode room = fixtures.createRoom();
        fixtures.assign(resident("Still here", null), room, lastMonth, null);
        User former = resident("Former", null);
        fixtures.assign(former, room, lastMonth, yesterday);
        User incoming = resident("Incoming", null);
        fixtures.assign(incoming, room, nextMonth, null);

        assertEquals(0, roommatesOf(former, "").size());
        assertEquals(0, roommatesOf(incoming, "").size());
        assertEquals(0, roommatesOf(resident("Never housed", null), "").size());
    }

    @Test
    void identifiersSentByTheClientAreIgnored() throws Exception {
        BuildingNode otherRoom = fixtures.createRoom();
        User stranger = resident("Stranger", null);
        fixtures.assign(stranger, otherRoom, lastMonth, null);
        fixtures.assign(resident("Stranger's roommate", null), otherRoom, lastMonth, null);
        User me = resident("Me", null);

        assertEquals(0, roommatesOf(me, "?userId=" + stranger.getId() + "&roomId=" + otherRoom.getId()).size());
    }

    @Test
    void otherRolesCannotUseIt() throws Exception {
        for (String role : new String[]{"ADMIN", "STAFF", "MANAGER", "VISITOR"}) {
            mvc.perform(get(PATH).with(asUser(fixtures.createUser(role)))).andExpect(status().isForbidden());
        }
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
    }

    private User resident(String name, String avatar) {
        User user = fixtures.createUser("USER");
        user.setFullName(name);
        user.setAvatar(avatar);
        return users.save(user);
    }

    private JsonNode roommatesOf(User caller, String query) throws Exception {
        String body = mvc.perform(get(PATH + query).with(asUser(caller))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).path("result");
    }
}
