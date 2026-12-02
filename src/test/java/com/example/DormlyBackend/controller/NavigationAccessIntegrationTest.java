package com.example.DormlyBackend.controller;

import com.example.DormlyBackend.configuration.security.UserPrincipal;
import com.example.DormlyBackend.entity.authentication.Navigation;
import com.example.DormlyBackend.entity.authentication.Permission;
import com.example.DormlyBackend.entity.authentication.Role;
import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.enums.PermissionAction;
import com.example.DormlyBackend.repository.NavigationRepository;
import com.example.DormlyBackend.repository.PermissionRepository;
import com.example.DormlyBackend.repository.RoleRepository;
import com.example.DormlyBackend.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import java.util.Set;
import java.util.UUID;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class NavigationAccessIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired PermissionRepository permissions;
    @Autowired NavigationRepository navigations;
    @Autowired EntityManager entityManager;
    User user;
    User manager;
    UUID rootId;

    @BeforeEach void setup() {
        Permission allowed = permission();
        Permission denied = permission();
        Role access = new Role(); access.setName("fixture-" + UUID.randomUUID()); access.setPermissions(Set.of(allowed)); access = roles.save(access);
        user = account("USER", access);
        manager = account("MANAGER", access);
        Navigation root = navigation(null, Set.of(allowed));
        Navigation visible = navigation(root, Set.of(allowed));
        navigation(root, Set.of(denied));
        navigation(root, Set.of());
        navigation(visible, Set.of(denied));
        rootId = root.getId();
        entityManager.flush(); entityManager.clear();
    }
    Permission permission() {
        Permission p = new Permission(); p.setResource("fixture"); p.setAction(PermissionAction.VIEW); p.setCode(UUID.randomUUID().toString());
        return permissions.save(p);
    }
    User account(String roleName, Role access) {
        Role base = roles.findByName(roleName).orElseThrow();
        User u = new User(); u.setEmail(UUID.randomUUID() + "@example.test"); u.setFullName("Example");
        u.setPassword(UUID.randomUUID().toString()); u.setActive(true); u.setRoles(Set.of(base, access));
        return users.save(u);
    }
    Navigation navigation(Navigation parent, Set<Permission> allowed) {
        Navigation n = new Navigation(); n.setName(UUID.randomUUID().toString()); n.setPath("/example"); n.setEnabled(true);
        n.setOrderIndex(1); n.setParent(parent); n.setPermissions(allowed); return navigations.save(n);
    }
    @Test void treeFiltersEachLevelAndHidesAuditIdentities() throws Exception {
        for (User u : new User[]{user, manager}) {
            String role = u == user ? "USER" : "MANAGER";
            mvc.perform(get("/api/navigations/me").with(user(u.getEmail()).roles(role)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.result", hasSize(1)))
                    .andExpect(jsonPath("$.result[0].children", hasSize(1)))
                    .andExpect(jsonPath("$.result[0].children[0].children", hasSize(0)))
                    .andExpect(jsonPath("$.result[0].createdBy").doesNotExist())
                    .andExpect(jsonPath("$.result[0].children[0].createdBy").doesNotExist())
                    .andExpect(jsonPath("$.result[0].updatedBy").doesNotExist())
                    .andExpect(jsonPath("$.result[0].children[0].updatedBy").doesNotExist());
        }
    }
    @Test void userAndManagerDoNotReceiveAuditIdentities() throws Exception {
        for (User u : new User[]{user, manager}) {
            String role = u == user ? "USER" : "MANAGER";
            mvc.perform(get("/api/navigations/me").with(user(u.getEmail()).roles(role)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.result[0].createdBy").doesNotExist());
        }
    }
    @Test void sessionPrincipalLoadsOwnPermissions() throws Exception {
        for (User u : new User[]{user, manager}) {
            String role = u == user ? "USER" : "MANAGER";
            var authorities = Set.of(new SimpleGrantedAuthority("ROLE_" + role));
            var principal = new UserPrincipal(u.getId(), u.getEmail(), u.getFullName(), authorities);
            var auth = new UsernamePasswordAuthenticationToken(principal, null, authorities);
            mvc.perform(get("/api/navigations/me").with(authentication(auth)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.result", hasSize(1)));
        }
    }
    @Test void adminNavigationApiRetainsMetadataAndChildren() throws Exception {
        mvc.perform(get("/api/navigations/{id}", rootId).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.children", hasSize(3)))
                .andExpect(jsonPath("$.result.createdBy").isNotEmpty())
                .andExpect(jsonPath("$.result.updatedBy").isNotEmpty());
    }
}
