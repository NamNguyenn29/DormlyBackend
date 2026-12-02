package com.example.DormlyBackend.controller;

import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.repository.*;
import com.example.DormlyBackend.support.InvoiceTestFixtures;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;
import java.util.UUID;

import static com.example.DormlyBackend.support.TestAuthentication.asUser;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A manager owns their account like anyone else, and gains nothing about other people. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ManagerSelfServiceIntegrationTest {

    private static final String PROFILE = "/api/users/me/profile";
    private static final String PASSWORD = "/api/users/me/update-password";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired PasswordEncoder encoder;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired NodeTypeRepository types;
    @Autowired BuildingNodeRepository buildings;
    @Autowired RoomAssignmentRepository assignments;
    @Autowired InvoiceRepository invoices;
    private InvoiceTestFixtures fixtures;
    private User manager;
    private User other;

    @BeforeEach
    void setUp() {
        fixtures = new InvoiceTestFixtures(users, roles, types, buildings, assignments, invoices);
        manager = fixtures.createUser("MANAGER");
        other = fixtures.createUser("USER");
    }

    @Test
    void readsOwnProfileOnly() throws Exception {
        mvc.perform(get(PROFILE).param("userId", other.getId().toString()).with(asUser(manager)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.email").value(manager.getEmail()))
                .andExpect(jsonPath("$.result.createdBy").doesNotExist())
                .andExpect(jsonPath("$.result.updatedBy").doesNotExist());
        mvc.perform(get("/api/users/{id}", other.getId()).with(asUser(manager))).andExpect(status().isForbidden());
        mvc.perform(get("/api/users/{id}", manager.getId()).with(asUser(manager))).andExpect(status().isForbidden());
    }

    @Test
    void editsOwnProfileOnly() throws Exception {
        String payload = json.writeValueAsString(Map.of("fullName", "Renamed", "id", other.getId()));

        mvc.perform(put(PROFILE).with(asUser(manager))
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.fullName").value("Renamed"));
        mvc.perform(put("/api/users/{id}", other.getId()).with(asUser(manager))
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isForbidden());

        assertEquals(other.getFullName(), users.findById(other.getId()).orElseThrow().getFullName());
    }

    @Test
    void cannotGrantThemselvesAnotherRole() throws Exception {
        mvc.perform(put(PROFILE).with(asUser(manager))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"ADMIN\"]}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void changesOwnPasswordOnly() throws Exception {
        String current = UUID.randomUUID().toString().substring(0, 12);
        String replacement = UUID.randomUUID().toString().substring(0, 12);
        manager.setPassword(encoder.encode(current));
        users.save(manager);
        other.setPassword(encoder.encode(current));
        users.save(other);
        String payload = json.writeValueAsString(
                Map.of("oldPassword", current, "newPassword", replacement, "confirmPassword", replacement,
                        "userId", other.getId()));

        mvc.perform(put("/api/users/{id}/update-password", other.getId()).with(asUser(manager))
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isForbidden());
        mvc.perform(put(PASSWORD).with(asUser(manager))
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk());

        assertTrue(encoder.matches(replacement, users.findById(manager.getId()).orElseThrow().getPassword()));
        assertTrue(encoder.matches(current, users.findById(other.getId()).orElseThrow().getPassword()));
    }

    @Test
    void passwordChangeRequiresTheirCurrentPassword() throws Exception {
        String current = UUID.randomUUID().toString();
        manager.setPassword(encoder.encode(current));
        users.save(manager);
        String payload = json.writeValueAsString(Map.of("newPassword", "replacement", "confirmPassword", "replacement"));

        mvc.perform(put(PASSWORD).with(asUser(manager)).contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isBadRequest());
        assertTrue(encoder.matches(current, users.findById(manager.getId()).orElseThrow().getPassword()));
    }

    @Test
    void otherRolesCannotUseTheManagerRoutes() throws Exception {
        for (String role : new String[]{"ADMIN", "STAFF", "USER", "VISITOR"}) {
            User caller = fixtures.createUser(role);
            mvc.perform(get(PROFILE).with(asUser(caller))).andExpect(status().isForbidden());
            mvc.perform(put(PROFILE).with(asUser(caller)).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
            mvc.perform(put(PASSWORD).with(asUser(caller)).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(get(PROFILE)).andExpect(status().isUnauthorized());
        mvc.perform(put(PROFILE)).andExpect(status().isUnauthorized());
        mvc.perform(put(PASSWORD)).andExpect(status().isUnauthorized());
    }

    @Test
    void stillReadsNoNoticesBuildingTreeOrPeople() throws Exception {
        for (String path : new String[]{"/api/announcements", "/api/building-nodes", "/api/building-nodes/tree/1",
                "/api/node-types", "/api/notifications/logs", "/api/residents", "/api/users",
                "/api/users/me/notifications", "/api/users/me/roommates", "/api/users/me/current-room",
                "/api/users/profile/student-profile", "/api/users/me/documents/user/" + other.getId()}) {
            mvc.perform(get(path).with(asUser(manager))).andExpect(status().isForbidden());
        }
        mvc.perform(put("/api/users/profile/student-profile").with(asUser(manager))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(patch("/api/users/toggle/{id}", manager.getId()).with(asUser(manager)))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/users/{id}", manager.getId()).with(asUser(manager)))
                .andExpect(status().isForbidden());
    }
}
