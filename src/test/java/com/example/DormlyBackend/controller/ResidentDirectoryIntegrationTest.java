package com.example.DormlyBackend.controller;

import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.entity.information.StudentProfile;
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
class ResidentDirectoryIntegrationTest {

    private static final String PATH = "/api/residents";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired NodeTypeRepository types;
    @Autowired BuildingNodeRepository buildings;
    @Autowired RoomAssignmentRepository assignments;
    @Autowired InvoiceRepository invoices;
    @Autowired StudentProfileRepository profiles;
    private InvoiceTestFixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new InvoiceTestFixtures(users, roles, types, buildings, assignments, invoices);
    }

    @Test
    void staffSeesResidentWithOnlyTheDirectoryFields() throws Exception {
        User resident = fixtures.createUser("USER");
        resident.setPhoneNumber("0900000001");
        resident.setDateOfBirth(LocalDateTime.of(2004, 5, 6, 0, 0));
        users.save(resident);
        saveStudentCode(resident, "SV-001");

        JsonNode entry = directoryAs(fixtures.createUser("STAFF")).get(resident.getId().toString());

        assertNotNull(entry, "resident must be listed");
        Set<String> fields = new TreeSet<>();
        entry.fieldNames().forEachRemaining(fields::add);
        assertEquals(new TreeSet<>(Set.of("id", "fullName", "email", "phoneNumber", "dateOfBirth",
                "studentCode", "isActive", "createdAt")), fields);
        assertEquals(resident.getEmail(), entry.get("email").asText());
        assertEquals(resident.getFullName(), entry.get("fullName").asText());
        assertEquals("0900000001", entry.get("phoneNumber").asText());
        assertEquals("2004-05-06T00:00:00", entry.get("dateOfBirth").asText());
        assertEquals("SV-001", entry.get("studentCode").asText());
        assertTrue(entry.get("isActive").asBoolean());
    }

    @Test
    void residentWithoutProfileOrActivationIsStillListed() throws Exception {
        User resident = fixtures.createUser("USER");
        resident.setActive(false);
        users.save(resident);

        JsonNode entry = directoryAs(fixtures.createUser("ADMIN")).get(resident.getId().toString());

        assertNotNull(entry);
        assertTrue(entry.get("studentCode").isNull());
        assertFalse(entry.get("isActive").asBoolean());
    }

    @Test
    void operatorAndNonResidentAccountsAreNeverListed() throws Exception {
        User admin = fixtures.createUser("ADMIN");
        User staff = fixtures.createUser("STAFF");
        User manager = fixtures.createUser("MANAGER");
        User outsider = fixtures.createUser("VISITOR");
        User residentAdmin = withExtraRole(fixtures.createUser("USER"), admin);
        User residentStaff = withExtraRole(fixtures.createUser("USER"), staff);
        User residentManager = withExtraRole(fixtures.createUser("USER"), manager);

        Map<String, JsonNode> directory = directoryAs(staff);

        for (User hidden : List.of(admin, staff, manager, outsider, residentAdmin, residentStaff, residentManager)) {
            assertFalse(directory.containsKey(hidden.getId().toString()), "must not list " + hidden.getEmail());
        }
    }

    @Test
    void otherRolesCannotReadTheDirectory() throws Exception {
        for (String role : new String[]{"USER", "MANAGER", "VISITOR"}) {
            mvc.perform(get(PATH).with(asUser(fixtures.createUser(role)))).andExpect(status().isForbidden());
        }
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
    }

    private Map<String, JsonNode> directoryAs(User caller) throws Exception {
        String body = mvc.perform(get(PATH).with(asUser(caller))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Map<String, JsonNode> byId = new HashMap<>();
        json.readTree(body).path("result").forEach(entry -> byId.put(entry.get("id").asText(), entry));
        return byId;
    }

    private User withExtraRole(User user, User holderOfRole) {
        Set<com.example.DormlyBackend.entity.authentication.Role> combined = new HashSet<>(user.getRoles());
        combined.addAll(holderOfRole.getRoles());
        user.setRoles(combined);
        return users.save(user);
    }

    private void saveStudentCode(User user, String code) {
        StudentProfile profile = new StudentProfile();
        profile.setId(user.getId());
        profile.setUser(user);
        profile.setStudentCode(code);
        profiles.save(profile);
    }
}
