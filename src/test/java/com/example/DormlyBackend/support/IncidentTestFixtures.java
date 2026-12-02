package com.example.DormlyBackend.support;

import com.example.DormlyBackend.configuration.security.UserPrincipal;
import com.example.DormlyBackend.entity.authentication.Role;
import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.entity.building.BuildingNode;
import com.example.DormlyBackend.entity.building.NodeType;
import com.example.DormlyBackend.entity.building.RoomAssignment;
import com.example.DormlyBackend.entity.ticket.Ticket;
import com.example.DormlyBackend.enums.TicketCategory;
import com.example.DormlyBackend.enums.TicketPriority;
import com.example.DormlyBackend.enums.TicketStatus;
import com.example.DormlyBackend.repository.BuildingNodeRepository;
import com.example.DormlyBackend.repository.NodeTypeRepository;
import com.example.DormlyBackend.repository.RoleRepository;
import com.example.DormlyBackend.repository.RoomAssignmentRepository;
import com.example.DormlyBackend.repository.TicketRepository;
import com.example.DormlyBackend.repository.UserRepository;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;

/**
 * Persists the people, building tree, room assignments and tickets that incident tests need.
 *
 * <p>Plain helper (no Spring annotations). Every call creates fresh rows with random identifiers, so
 * tests sharing one database never see each other's areas or residents.
 */
public class IncidentTestFixtures {

    private final UserRepository users;
    private final RoleRepository roles;
    private final NodeTypeRepository nodeTypes;
    private final BuildingNodeRepository nodes;
    private final RoomAssignmentRepository assignments;
    private final TicketRepository tickets;

    public IncidentTestFixtures(UserRepository users,
                                RoleRepository roles,
                                NodeTypeRepository nodeTypes,
                                BuildingNodeRepository nodes,
                                RoomAssignmentRepository assignments,
                                TicketRepository tickets) {
        this.users = users;
        this.roles = roles;
        this.nodeTypes = nodeTypes;
        this.nodes = nodes;
        this.assignments = assignments;
        this.tickets = tickets;
    }

    /** An active account holding exactly the given roles. */
    public User user(String fullName, String... roleNames) {
        User user = new User();
        user.setEmail("inc-" + UUID.randomUUID() + "@test.com");
        user.setFullName(fullName);
        user.setPassword("pass");
        user.setActive(true);
        Set<Role> held = new HashSet<>();
        for (String name : roleNames) {
            held.add(roles.findByName(name).orElseGet(() -> {
                Role role = new Role();
                role.setName(name);
                return roles.save(role);
            }));
        }
        user.setRoles(held);
        return users.save(user);
    }

    public void deactivate(User user) {
        user.setActive(false);
        users.save(user);
    }

    /** A building, floor or room under {@code parent} (null for a root). */
    public BuildingNode node(String name, BuildingNode parent) {
        return node(name, parent, null);
    }

    /** A room: a leaf with a capacity. */
    public BuildingNode room(String name, BuildingNode parent) {
        return node(name, parent, 4L);
    }

    private BuildingNode node(String name, BuildingNode parent, Long capacity) {
        NodeType type = new NodeType();
        type.setName("INC-" + UUID.randomUUID());
        type.setLevel(parent == null ? 1 : 2);
        type = nodeTypes.save(type);

        BuildingNode node = new BuildingNode();
        node.setNodeType(type);
        node.setName(name);
        node.setParent(parent);
        node.setMaxCapacity(capacity);
        node.setStatus("AVAILABLE");
        return nodes.save(node);
    }

    /** A stay that started a day ago and has no end. */
    public RoomAssignment moveIn(User user, BuildingNode room) {
        return stay(user, room, LocalDateTime.now().minusDays(1), null);
    }

    public RoomAssignment stay(User user, BuildingNode room, LocalDateTime start, LocalDateTime end) {
        RoomAssignment assignment = new RoomAssignment();
        assignment.setUser(user);
        assignment.setRoomNode(room);
        assignment.setStartDate(start);
        assignment.setEndDate(end);
        return assignments.save(assignment);
    }

    public Ticket ticket(User reporter, BuildingNode room, TicketStatus status, String title) {
        Ticket ticket = new Ticket();
        ticket.setCode("TKT-I" + UUID.randomUUID().toString().substring(0, 7).toUpperCase());
        ticket.setTitle(title);
        ticket.setDescription("Private description of " + title);
        ticket.setCategory(TicketCategory.FACILITY);
        ticket.setReporter(reporter);
        ticket.setBuildingNode(room);
        ticket.setStatus(status);
        ticket.setPriority(TicketPriority.MEDIUM);
        return tickets.save(ticket);
    }

    /** Signs a MockMvc request in as {@code user}, with the authorities a real token would carry. */
    public static RequestPostProcessor as(User user) {
        Set<SimpleGrantedAuthority> authorities = user.getRoles().stream()
                .map(role -> new SimpleGrantedAuthority("ROLE_" + role.getName().toUpperCase()))
                .collect(Collectors.toSet());
        UserPrincipal principal = new UserPrincipal(user.getId(), user.getEmail(), user.getFullName(), authorities);
        return authentication(new UsernamePasswordAuthenticationToken(principal, null, authorities));
    }
}
