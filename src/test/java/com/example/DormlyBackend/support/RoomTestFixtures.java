package com.example.DormlyBackend.support;

import com.example.DormlyBackend.configuration.security.UserPrincipal;
import com.example.DormlyBackend.entity.authentication.Role;
import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.entity.building.BuildingNode;
import com.example.DormlyBackend.entity.building.NodeType;
import com.example.DormlyBackend.enums.Gender;
import com.example.DormlyBackend.repository.BuildingNodeRepository;
import com.example.DormlyBackend.repository.NodeTypeRepository;
import com.example.DormlyBackend.repository.RoleRepository;
import com.example.DormlyBackend.repository.UserRepository;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;

/**
 * Builds persisted users and a building/room tree for room assignment and transfer tests.
 *
 * <p>Plain helper (no Spring annotations): tests construct it with their autowired repositories.
 * Every call creates fresh rows with random identifiers so tests never collide with each other.
 */
public class RoomTestFixtures {

    private static final int BUILDING_LEVEL = 1;
    private static final int FLOOR_LEVEL = 3;
    private static final int ROOM_LEVEL = 4;

    private final UserRepository users;
    private final RoleRepository roles;
    private final NodeTypeRepository nodeTypes;
    private final BuildingNodeRepository nodes;

    public RoomTestFixtures(UserRepository users, RoleRepository roles,
                            NodeTypeRepository nodeTypes, BuildingNodeRepository nodes) {
        this.users = users;
        this.roles = roles;
        this.nodeTypes = nodeTypes;
        this.nodes = nodes;
    }

    /**
     * @param gender may be null to model a student whose gender was never recorded
     */
    public User student(Gender gender) {
        return user("USER", gender);
    }

    public User staff() {
        return user("STAFF", null);
    }

    /** An {@code AVAILABLE} room with no gender policy of its own, under a fresh building. */
    public BuildingNode room(long capacity) {
        return room(capacity, null, "AVAILABLE");
    }

    /**
     * @param genderPolicy may be null for a room without a policy
     */
    public BuildingNode room(long capacity, Gender genderPolicy, String status) {
        BuildingNode building = node("Building", BUILDING_LEVEL, null, null, null, "AVAILABLE");
        return node("Room", ROOM_LEVEL, building, capacity, genderPolicy, status);
    }

    /**
     * An {@code ENABLE} floor shaped like the seed data: level 3, no capacity of its own, holding one
     * closed room.
     */
    public BuildingNode floorWithClosedRoom() {
        BuildingNode building = node("Building", BUILDING_LEVEL, null, null, null, "AVAILABLE");
        BuildingNode floor = node("Floor", FLOOR_LEVEL, building, null, null, "ENABLE");
        node("Room", ROOM_LEVEL, floor, 1L, null, "DISABLE");
        return floor;
    }

    private User user(String roleName, Gender gender) {
        Role role = roles.findByName(roleName).orElseGet(() -> {
            Role created = new Role();
            created.setName(roleName);
            return roles.save(created);
        });
        User user = new User();
        user.setEmail("room-" + UUID.randomUUID() + "@test.com");
        user.setFullName("User " + roleName);
        user.setPassword("pass");
        user.setActive(true);
        user.setGender(gender);
        user.setRoles(Set.of(role));
        return users.save(user);
    }

    private BuildingNode node(String typeName, int level, BuildingNode parent, Long capacity,
                              Gender genderPolicy, String status) {
        NodeType type = new NodeType();
        type.setName(typeName + "-" + UUID.randomUUID());
        type.setLevel(level);
        BuildingNode node = new BuildingNode();
        node.setNodeType(nodeTypes.save(type));
        node.setParent(parent);
        node.setName(typeName + " " + UUID.randomUUID());
        node.setMaxCapacity(capacity);
        node.setGenderPolicy(genderPolicy);
        node.setStatus(status);
        return nodes.save(node);
    }

    /** MockMvc authentication matching what the JWT filter would build for this user. */
    public static RequestPostProcessor as(User user) {
        Set<SimpleGrantedAuthority> authorities = user.getRoles().stream()
                .map(role -> new SimpleGrantedAuthority("ROLE_" + role.getName().toUpperCase()))
                .collect(Collectors.toSet());
        return authentication(new UsernamePasswordAuthenticationToken(
                new UserPrincipal(user.getId(), user.getEmail(), user.getFullName(), authorities),
                null, authorities));
    }
}
