package com.example.DormlyBackend.service.ticket;

import com.example.DormlyBackend.dto.request.CreateTicketRequest;
import com.example.DormlyBackend.dto.response.TicketSummaryResponseDto;
import com.example.DormlyBackend.entity.authentication.Role;
import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.entity.building.BuildingNode;
import com.example.DormlyBackend.entity.building.NodeType;
import com.example.DormlyBackend.enums.TicketCategory;
import com.example.DormlyBackend.enums.TicketStatus;
import com.example.DormlyBackend.repository.BuildingNodeRepository;
import com.example.DormlyBackend.repository.NodeTypeRepository;
import com.example.DormlyBackend.repository.RoleRepository;
import com.example.DormlyBackend.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
@ActiveProfiles("test")
class TicketSummaryLocationIntegrationTest {

    @Autowired
    private TicketMeService meService;

    @Autowired
    private TicketAdminService adminService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private NodeTypeRepository nodeTypeRepository;

    @Autowired
    private BuildingNodeRepository buildingNodeRepository;

    private User user(String roleName) {
        Role role = roleRepository.findByName(roleName).orElseGet(() -> {
            Role created = new Role();
            created.setName(roleName);
            return roleRepository.save(created);
        });
        User user = new User();
        user.setEmail("location-" + UUID.randomUUID() + "@test.com");
        user.setFullName("Location " + roleName);
        user.setPassword("pass");
        user.setActive(true);
        user.setRoles(Set.of(role));
        return userRepository.save(user);
    }

    private BuildingNode room() {
        NodeType type = new NodeType();
        type.setName("ROOM-" + UUID.randomUUID());
        type.setLevel(3);
        type = nodeTypeRepository.save(type);
        BuildingNode room = new BuildingNode();
        room.setNodeType(type);
        room.setName("A1-301");
        room.setStatus("AVAILABLE");
        return buildingNodeRepository.save(room);
    }

    private static TicketSummaryResponseDto byId(Iterable<TicketSummaryResponseDto> summaries, UUID id) {
        for (TicketSummaryResponseDto summary : summaries) {
            if (summary.getId().equals(id)) {
                return summary;
            }
        }
        throw new AssertionError("Ticket " + id + " is missing from the summaries");
    }

    @Test
    @DisplayName("Own list, staff list and board summaries name the ticket's room")
    void summariesCarryTheRoom() {
        User reporter = user("USER");
        User admin = user("ADMIN");
        BuildingNode room = room();
        CreateTicketRequest request = new CreateTicketRequest();
        request.setTitle("No water");
        request.setDescription("The tap has been dry since this morning");
        request.setCategory(TicketCategory.FACILITY);
        request.setBuildingNodeId(room.getId());
        UUID id = meService.createTicket(reporter.getId(), request, null).getId();

        TicketSummaryResponseDto own = byId(meService.listTickets(reporter.getId(), null), id);
        TicketSummaryResponseDto listed = byId(adminService.listTickets(null, null, null, reporter.getId(), null,
                null, false, null, null, null, null, null, PageRequest.of(0, 20), admin.getId()), id);
        TicketSummaryResponseDto boarded = byId(adminService.getBoard(admin.getId()).get(TicketStatus.OPEN), id);

        for (TicketSummaryResponseDto summary : new TicketSummaryResponseDto[]{own, listed, boarded}) {
            assertEquals(room.getId(), summary.getBuildingNodeId());
            assertEquals("A1-301", summary.getBuildingNodeName());
        }
    }
}
