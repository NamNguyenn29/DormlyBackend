package com.example.DormlyBackend.controller;

import com.example.DormlyBackend.configuration.security.UserPrincipal;
import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.entity.building.TransferRequest;
import com.example.DormlyBackend.enums.InvoiceStatus;
import com.example.DormlyBackend.repository.*;
import com.example.DormlyBackend.support.InvoiceTestFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.hamcrest.Matchers.hasSize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "app.storage.root=/tmp/dormly-access-contract")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AccessContractIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder encoder;
    @Autowired RoleRepository roles;
    @Autowired RequestCodeRepository requestCodes;
    @Autowired com.example.DormlyBackend.service.AuthService authService;
    @Autowired NodeTypeRepository types;
    @Autowired BuildingNodeRepository buildings;
    @Autowired RoomAssignmentRepository assignments;
    @Autowired InvoiceRepository invoices;
    @Autowired TransferRequestRepository transfers;
    InvoiceTestFixtures fixtures;
    @BeforeEach void setup() { fixtures = new InvoiceTestFixtures(users, roles, types, buildings, assignments, invoices); }
    RequestPostProcessor auth(User user) {
        Set<SimpleGrantedAuthority> authorities = user.getRoles().stream().map(r -> new SimpleGrantedAuthority("ROLE_" + r.getName().toUpperCase())).collect(Collectors.toSet());
        return authentication(new UsernamePasswordAuthenticationToken(new UserPrincipal(user.getId(), user.getEmail(), user.getFullName(), authorities), null, authorities));
    }
    @Test void userCannotChangeRoles() throws Exception {
        User user = fixtures.createUser("USER");
        mvc.perform(put("/api/users/{id}", user.getId()).with(auth(user)).contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"ADMIN\"]}")).andExpect(status().isForbidden());
    }
    @Test void userCannotListPrivateRecords() throws Exception {
        User user = fixtures.createUser("USER");
        for (String path : new String[]{"/api/users", "/api/users/me/documents/grouped-by-user-id", "/api/users/profile/student-profiles", "/api/audit-logs", "/api/room-assignments", "/api/roles", "/api/notifications/logs"}) {
            mvc.perform(get(path).with(auth(user))).andExpect(status().isForbidden());
        }
    }
    @Test void userCannotReviewTransfer() throws Exception {
        User user = fixtures.createUser("USER");
        var invoice = fixtures.createInvoice(user, InvoiceStatus.UNPAID);
        TransferRequest transfer = new TransferRequest();
        transfer.setUser(user);
        transfer.setFromRoom(invoice.getRoomAssignment().getRoomNode());
        transfer = transfers.save(transfer);
        mvc.perform(patch("/api/transfer-request/{id}/status", transfer.getId()).with(auth(user)).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"APPROVED\"}")).andExpect(status().isForbidden());
    }
    @Test void newDocumentAwaitsReview() throws Exception {
        User user = fixtures.createUser("USER");
        MockMultipartFile file = new MockMultipartFile("file", "sample.png", "image/png", new byte[]{1, 2, 3});
        mvc.perform(multipart("/api/users/me/documents").file(file).file(new MockMultipartFile("documentType", "", "text/plain", "CCCD_FRONT".getBytes())).file(new MockMultipartFile("status", "", "text/plain", "APPROVED".getBytes())).file(new MockMultipartFile("rejectReason", "", "text/plain", "client".getBytes())).with(auth(user)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.status").value("PENDING")).andExpect(jsonPath("$.result.rejectReason").doesNotExist());
    }
    @Test void sameRolesAreAcceptedForOwner() throws Exception {
        User user = fixtures.createUser("USER");
        mvc.perform(put("/api/users/{id}", user.getId()).with(auth(user)).contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"USER\"],\"fullName\":\"Updated\"}")).andExpect(status().isOk());
    }
    @Test void cannotEditAnotherAccount() throws Exception {
        User user = fixtures.createUser("USER");
        User other = fixtures.createUser("USER");
        mvc.perform(put("/api/users/{id}", other.getId()).with(auth(user)).contentType(MediaType.APPLICATION_JSON).content("{\"fullName\":\"Updated\"}")).andExpect(status().isForbidden());
    }
    @Test void anonymousCannotListAccounts() throws Exception {
        mvc.perform(get("/api/users")).andExpect(status().isUnauthorized());
    }
    @Test void ownerCanSeeOnlyOwnTransfers() throws Exception {
        User user = fixtures.createUser("USER");
        User other = fixtures.createUser("USER");
        var first = fixtures.createInvoice(user, InvoiceStatus.UNPAID);
        var second = fixtures.createInvoice(other, InvoiceStatus.UNPAID);
        TransferRequest own = new TransferRequest();
        own.setUser(user); own.setFromRoom(first.getRoomAssignment().getRoomNode()); own = transfers.save(own);
        TransferRequest foreign = new TransferRequest();
        foreign.setUser(other); foreign.setFromRoom(second.getRoomAssignment().getRoomNode()); foreign = transfers.save(foreign);
        mvc.perform(get("/api/transfer-request").with(auth(user))).andExpect(status().isOk()).andExpect(jsonPath("$.result", hasSize(1)));
        mvc.perform(get("/api/transfer-request/{id}", own.getId()).with(auth(user))).andExpect(status().isOk());
        mvc.perform(get("/api/transfer-request/{id}", foreign.getId()).with(auth(user))).andExpect(status().isForbidden());
    }
    @Test void structuralAndPermissionChangesRequireAdmin() throws Exception {
        User staff = fixtures.createUser("STAFF");
        mvc.perform(get("/api/permissions").with(auth(staff))).andExpect(status().isForbidden());
        mvc.perform(delete("/api/building-nodes/{id}", UUID.randomUUID()).with(auth(staff))).andExpect(status().isForbidden());
        mvc.perform(delete("/api/node-types/{id}", UUID.randomUUID()).with(auth(staff))).andExpect(status().isForbidden());
    }
    @Test void studentCanReadReferenceData() throws Exception {
        User user = fixtures.createUser("USER");
        mvc.perform(get("/api/building-nodes").with(auth(user))).andExpect(status().isOk());
        mvc.perform(get("/api/node-types").with(auth(user))).andExpect(status().isOk());
    }
    @Test void administratorCanResetAnotherPassword() throws Exception {
        User admin = fixtures.createUser("ADMIN");
        User user = fixtures.createUser("USER");
        String current = UUID.randomUUID().toString();
        String replacement = UUID.randomUUID().toString();
        user.setPassword(encoder.encode(current)); users.save(user);
        String payload = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(java.util.Map.of("newPassword", replacement, "confirmPassword", replacement));
        int response = mvc.perform(put("/api/users/{id}/update-password", user.getId()).with(auth(admin)).contentType(MediaType.APPLICATION_JSON).content(payload)).andReturn().getResponse().getStatus();
        org.junit.jupiter.api.Assertions.assertEquals(200, response);
    }
    @Test void referencesHideAuditIdentities() throws Exception {
        User user = fixtures.createUser("USER");
        var invoice = fixtures.createInvoice(user, InvoiceStatus.UNPAID);
        var room = invoice.getRoomAssignment().getRoomNode();
        mvc.perform(get("/api/building-nodes/{id}", room.getId()).with(auth(user)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.createdBy").doesNotExist()).andExpect(jsonPath("$.result.updatedBy").doesNotExist());
        mvc.perform(get("/api/node-types/{id}", room.getNodeType().getId()).with(auth(user)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.createdBy").doesNotExist()).andExpect(jsonPath("$.result.updatedBy").doesNotExist());
    }
    @Test void unknownRoutesAreDenied() throws Exception {
        User user = fixtures.createUser("USER");
        mvc.perform(get("/api/unlisted-route").with(auth(user))).andExpect(status().isForbidden());
    }
    @Test void navigationAdministrationRequiresAdmin() throws Exception {
        User user = fixtures.createUser("USER");
        mvc.perform(get("/api/navigations").with(auth(user))).andExpect(status().isForbidden());
    }
    @Test void managerCanReadAggregateMetricsOnly() throws Exception {
        User manager = fixtures.createUser("MANAGER");
        mvc.perform(get("/api/tickets/metrics").with(auth(manager))).andExpect(status().isOk());
        mvc.perform(get("/api/tickets/metrics/records").with(auth(manager))).andExpect(status().isForbidden());
        mvc.perform(get("/api/users").with(auth(manager))).andExpect(status().isForbidden());
    }
    @Test void staffCanCreateAnnouncement() throws Exception {
        User staff = fixtures.createUser("STAFF");
        mvc.perform(post("/api/announcements").with(auth(staff)).contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Test\",\"content\":\"Test\",\"priority\":\"NORMAL\",\"author\":\"Test\"}")).andExpect(status().isOk());
    }
    @Test void documentsByUserAllowOwnerAndRejectOtherUser() throws Exception {
        User user = fixtures.createUser("USER");
        User other = fixtures.createUser("USER");
        mvc.perform(get("/api/users/me/documents/user/{id}", user.getId()).with(auth(user))).andExpect(status().isOk());
        mvc.perform(get("/api/users/me/documents/user/{id}", other.getId()).with(auth(user))).andExpect(status().isForbidden());
    }
    @Test void replacingDocumentRestartsReview() throws Exception {
        User user = fixtures.createUser("USER");
        User staff = fixtures.createUser("STAFF");
        var request = multipart("/api/users/me/documents")
                .file(new MockMultipartFile("file", "sample.png", "image/png", new byte[]{1}))
                .file(new MockMultipartFile("documentType", "", "text/plain", "CCCD_FRONT".getBytes()))
                .file(new MockMultipartFile("status", "", "text/plain", "REJECTED".getBytes()))
                .file(new MockMultipartFile("rejectReason", "", "text/plain", "client".getBytes()));
        String body = mvc.perform(request.with(auth(user))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String documentId = new com.fasterxml.jackson.databind.ObjectMapper().readTree(body).path("result").path("id").asText();
        mvc.perform(patch("/api/users/me/documents/{id}/status", documentId).with(auth(staff)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"REJECTED\",\"rejectReason\":\"review\"}")).andExpect(status().isOk());
        mvc.perform(multipart("/api/users/me/documents")
                .file(new MockMultipartFile("file", "sample.png", "image/png", new byte[]{2}))
                .file(new MockMultipartFile("documentType", "", "text/plain", "CCCD_FRONT".getBytes()))
                .file(new MockMultipartFile("status", "", "text/plain", "APPROVED".getBytes()))
                .file(new MockMultipartFile("rejectReason", "", "text/plain", "client".getBytes())).with(auth(user)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.status").value("PENDING"))
                .andExpect(jsonPath("$.result.rejectReason").doesNotExist());
    }
    @Test void registrationDoesNotAcceptClientRoles() {
        String email = UUID.randomUUID() + "@example.test";
        String code = UUID.randomUUID().toString();
        var requestCode = new com.example.DormlyBackend.entity.authentication.RequestCode();
        requestCode.setCode(code); requestCode.setRecipientContact(email);
        requestCode.setPurpose(com.example.DormlyBackend.enums.PurposeCode.REGISTRATION);
        requestCode.setExpiryTime(java.time.LocalDateTime.now().plusMinutes(5));
        requestCodes.save(requestCode);
        var request = com.example.DormlyBackend.dto.request.RegisterRequest.builder().email(email)
                .password(UUID.randomUUID().toString()).fullName("Example").registrationCode(code).roles(Set.of("ADMIN")).build();
        authService.register(request, null, null);
        var registered = users.findUserWithRolesByEmail(email).orElseThrow();
        org.junit.jupiter.api.Assertions.assertEquals(Set.of("USER"), registered.getRoles().stream()
                .map(role -> role.getName().toUpperCase()).collect(Collectors.toSet()));
    }
    @Test void publicAuthenticationRoutesReachApplication() throws Exception {
        for (String path : new String[]{"/api/v1/auth/login", "/api/v1/auth/refresh", "/api/request-code/register-code"}) {
            Object handler = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andReturn().getHandler();
            org.junit.jupiter.api.Assertions.assertInstanceOf(org.springframework.web.method.HandlerMethod.class, handler);
        }
        Object registerHandler = mvc.perform(multipart("/api/v1/auth/register")).andReturn().getHandler();
        org.junit.jupiter.api.Assertions.assertInstanceOf(org.springframework.web.method.HandlerMethod.class, registerHandler);
    }
    @Test void staffMayOperateDocumentsButNotManageAccounts() throws Exception {
        User staff = fixtures.createUser("STAFF");
        mvc.perform(get("/api/users/me/documents/grouped-by-user-id").with(auth(staff))).andExpect(status().isOk());
        mvc.perform(get("/api/users/profile/student-profiles").with(auth(staff))).andExpect(status().isOk());
        mvc.perform(get("/api/users").with(auth(staff))).andExpect(status().isForbidden());
        mvc.perform(patch("/api/users/toggle/{id}", staff.getId()).with(auth(staff))).andExpect(status().isForbidden());
    }
    @Test void passwordChangesRequireOwnershipOrAdmin() throws Exception {
        User user = fixtures.createUser("USER");
        User other = fixtures.createUser("USER");
        String current = UUID.randomUUID().toString();
        String replacement = UUID.randomUUID().toString();
        user.setPassword(encoder.encode(current)); users.save(user);
        String payload = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(java.util.Map.of("oldPassword", current, "newPassword", replacement, "confirmPassword", replacement));
        int otherStatus = mvc.perform(put("/api/users/{id}/update-password", other.getId()).with(auth(user)).contentType(MediaType.APPLICATION_JSON).content(payload)).andReturn().getResponse().getStatus();
        int ownStatus = mvc.perform(put("/api/users/{id}/update-password", user.getId()).with(auth(user)).contentType(MediaType.APPLICATION_JSON).content(payload)).andReturn().getResponse().getStatus();
        org.junit.jupiter.api.Assertions.assertEquals(403, otherStatus);
        org.junit.jupiter.api.Assertions.assertEquals(200, ownStatus);
    }
    @Test void documentFileUsesOwnerOrOperatorRoles() throws Exception {
        User owner = fixtures.createUser("USER"); User other = fixtures.createUser("USER");
        User manager = fixtures.createUser("MANAGER"); User staff = fixtures.createUser("STAFF"); User admin = fixtures.createUser("ADMIN");
        String body = mvc.perform(multipart("/api/users/me/documents")
                .file(new MockMultipartFile("file", "sample.png", "image/png", new byte[]{1}))
                .file(new MockMultipartFile("documentType", "", "text/plain", "CCCD_FRONT".getBytes()))
                .file(new MockMultipartFile("status", "", "text/plain", "PENDING".getBytes())).with(auth(owner)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String path = new com.fasterxml.jackson.databind.ObjectMapper().readTree(body).path("result").path("fileUrl").asText();
        mvc.perform(get(path).with(auth(owner))).andExpect(status().isOk());
        mvc.perform(get(path).with(auth(staff))).andExpect(status().isOk());
        mvc.perform(get(path).with(auth(admin))).andExpect(status().isOk());
        mvc.perform(get(path).with(auth(other))).andExpect(status().isForbidden());
        mvc.perform(get(path).with(auth(manager))).andExpect(status().isForbidden());
    }
    @Test void nonMatrixRolesCannotReadEvenOwnInvoice() throws Exception {
        for (String role : new String[]{"STUDENT", "MANAGER"}) {
            User user = fixtures.createUser(role);
            var invoice = fixtures.createInvoice(user, InvoiceStatus.UNPAID);
            mvc.perform(get("/api/invoices/{id}", invoice.getId()).with(auth(user))).andExpect(status().isForbidden());
            mvc.perform(get("/api/users/me/invoices").with(auth(user))).andExpect(status().isForbidden());
        }
    }
    @Test void managerCannotUseTicketOperations() throws Exception {
        User manager = fixtures.createUser("MANAGER");
        mvc.perform(get("/api/users/me/tickets").with(auth(manager))).andExpect(status().isForbidden());
        mvc.perform(get("/api/users/{id}", manager.getId()).with(auth(manager))).andExpect(status().isForbidden());
        mvc.perform(post("/api/users/me/tickets").with(auth(manager))).andExpect(status().isForbidden());
    }
    @Test void malformedRoleSetCannotChangePermissions() throws Exception {
        User user = fixtures.createUser("USER");
        mvc.perform(put("/api/users/{id}", user.getId()).with(auth(user)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"roles\":[\"USER\",null]}")).andExpect(status().isForbidden());
    }
    @Test void selfPasswordChangeRequiresOldPassword() throws Exception {
        User user = fixtures.createUser("USER");
        String replacement = UUID.randomUUID().toString();
        String payload = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(java.util.Map.of("newPassword", replacement, "confirmPassword", replacement));
        int result = mvc.perform(put("/api/users/{id}/update-password", user.getId()).with(auth(user))
                .contentType(MediaType.APPLICATION_JSON).content(payload)).andReturn().getResponse().getStatus();
        org.junit.jupiter.api.Assertions.assertEquals(400, result);
    }
    @Test void rolesOutsideMatrixCannotUseSelfService() throws Exception {
        for (String role : new String[]{"STUDENT", "VISITOR"}) {
            User user = fixtures.createUser(role);
            for (String path : new String[]{"/api/users/" + user.getId(), "/api/users/me/tickets", "/api/users/me/documents", "/api/users/profile/student-profile", "/api/building-nodes", "/api/navigations/me", "/uploads/user-documents/example.png"}) {
                mvc.perform(get(path).with(auth(user))).andExpect(status().isForbidden());
            }
        }
    }
}
