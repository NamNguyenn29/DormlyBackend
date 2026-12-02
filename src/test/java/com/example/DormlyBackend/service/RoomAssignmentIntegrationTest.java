package com.example.DormlyBackend.service;

import com.example.DormlyBackend.dto.request.BuildingNodeRequest;
import com.example.DormlyBackend.dto.request.RoomAssignmentRequest;
import com.example.DormlyBackend.dto.response.RoomAssignmentResponseDto;
import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.entity.building.BuildingNode;
import com.example.DormlyBackend.entity.building.RoomAssignment;
import com.example.DormlyBackend.enums.Gender;
import com.example.DormlyBackend.exception.model.ValidationException;
import com.example.DormlyBackend.repository.BuildingNodeRepository;
import com.example.DormlyBackend.repository.NodeTypeRepository;
import com.example.DormlyBackend.repository.RoleRepository;
import com.example.DormlyBackend.repository.RoomAssignmentRepository;
import com.example.DormlyBackend.repository.UserRepository;
import com.example.DormlyBackend.support.RoomTestFixtures;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Hard conditions, assignment history and the occupancy counter.
 *
 * <p>Each test runs in a rolled-back transaction after closing every pre-existing room, so automatic
 * assignment only ever sees the rooms the test itself creates.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class RoomAssignmentIntegrationTest {

    @Autowired RoomAssignmentService service;
    @Autowired BuildingNodeService buildingNodeService;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired NodeTypeRepository nodeTypes;
    @Autowired BuildingNodeRepository nodes;
    @Autowired RoomAssignmentRepository assignments;
    @Autowired EntityManager entityManager;
    @Autowired JdbcTemplate jdbc;

    private RoomTestFixtures fixtures;

    @BeforeEach
    void closeExistingRooms() {
        fixtures = new RoomTestFixtures(users, roles, nodeTypes, nodes);
        jdbc.update("UPDATE building_nodes SET status = 'DISABLE'");
    }

    @Test
    void reassignmentReleasesTheOldRoom() {
        User student = fixtures.student(Gender.MALE);
        BuildingNode first = fixtures.room(2);
        BuildingNode second = fixtures.room(2);
        BuildingNode third = fixtures.room(2);

        service.assignManual(request(student, first, now().minusDays(2), null));
        service.assignManual(request(student, second, now().minusDays(1), null));
        service.assignManual(request(student, third, now(), null));

        assertEquals(0L, occupancy(first));
        assertEquals(0L, occupancy(second));
        assertEquals(1L, occupancy(third));
        assertEquals(1, openStays(student).size());
    }

    @Test
    void automaticReassignmentReleasesTheOldRoom() {
        User student = fixtures.student(Gender.MALE);
        BuildingNode old = fixtures.room(2);
        service.assignManual(request(student, old, now().minusDays(1), null));
        close(old);
        BuildingNode target = fixtures.room(2);

        RoomAssignmentResponseDto result = autoAssign(student);

        assertEquals(target.getId(), result.getRoomNodeId());
        assertEquals(0L, occupancy(old));
        assertEquals(1L, occupancy(target));
        assertEquals(1, openStays(student).size());
    }

    @Test
    void automaticAssignmentKeepsTheCurrentRoomWithoutDuplicatingTheStay() {
        User student = fixtures.student(Gender.MALE);
        BuildingNode only = fixtures.room(1);
        UUID current = service.assignManual(request(student, only, now().minusDays(1), null)).getId();

        assertEquals(current, autoAssign(student).getId());
        assertEquals(1, assignments.findByUser_Id(student.getId()).size());
        assertEquals(1L, occupancy(only));
    }

    @Test
    void automaticAssignmentUsesRoomsCreatedWithTheDefaultStatus() {
        BuildingNode template = fixtures.room(1, null, "DISABLE");
        BuildingNodeRequest request = BuildingNodeRequest.builder()
                .name("Room with default status")
                .maxCapacity(2L)
                .nodeTypeId(template.getNodeType().getId().toString())
                .parentId(template.getParent().getId().toString())
                .build();
        UUID created = buildingNodeService.create(request).getId();

        assertEquals(created, autoAssign(fixtures.student(Gender.FEMALE)).getRoomNodeId());
    }

    @Test
    void automaticAssignmentNeverPicksAFloor() {
        fixtures.floorWithClosedRoom();

        ValidationException refused = assertThrows(ValidationException.class,
                () -> autoAssign(fixtures.student(Gender.FEMALE)));

        assertEquals("room", refused.getFieldErrors().get(0).field());
    }

    @Test
    void automaticAssignmentNeverRelaxesTheGenderPolicy() {
        BuildingNode maleOnly = fixtures.room(2, Gender.MALE, "AVAILABLE");
        User student = fixtures.student(Gender.FEMALE);

        ValidationException refused = assertThrows(ValidationException.class, () -> autoAssign(student));

        assertTrue(refused.getFieldErrors().get(0).message().contains("GENDER_NOT_ALLOWED"),
                refused.getFieldErrors().get(0).message());
        assertEquals(0L, occupancy(maleOnly));
        assertTrue(assignments.findByUser_Id(student.getId()).isEmpty());
    }

    @Test
    void automaticAssignmentNeverMixesGendersInARoomWithoutPolicy() {
        BuildingNode room = fixtures.room(2);
        service.assignManual(request(fixtures.student(Gender.MALE), room, now(), null));

        assertThrows(ValidationException.class, () -> autoAssign(fixtures.student(Gender.FEMALE)));
        assertEquals(1L, occupancy(room));
    }

    @Test
    void manualAssignmentRefusesToMixGenders() {
        BuildingNode room = fixtures.room(2);
        service.assignManual(request(fixtures.student(Gender.MALE), room, now(), null));

        assertRefused("GENDER_NOT_ALLOWED",
                () -> service.assignManual(request(fixtures.student(Gender.FEMALE), room, now(), null)));
    }

    @Test
    void unknownGenderCannotEnterARestrictedRoom() {
        BuildingNode femaleOnly = fixtures.room(2, Gender.FEMALE, "AVAILABLE");

        assertRefused("GENDER_UNVERIFIABLE",
                () -> service.assignManual(request(fixtures.student(null), femaleOnly, now(), null)));
    }

    @Test
    void manualAssignmentRefusesAClosedRoom() {
        BuildingNode closed = fixtures.room(2, null, "DISABLE");

        assertRefused("ROOM_UNAVAILABLE",
                () -> service.assignManual(request(fixtures.student(Gender.MALE), closed, now(), null)));
    }

    @Test
    void refusedReassignmentLeavesTheCurrentStayUntouched() {
        User student = fixtures.student(Gender.MALE);
        BuildingNode current = fixtures.room(1);
        BuildingNode full = fixtures.room(1);
        service.assignManual(request(student, current, now().minusDays(1), null));
        service.assignManual(request(fixtures.student(Gender.MALE), full, now(), null));

        assertRefused("ROOM_FULL", () -> service.assignManual(request(student, full, now(), null)));

        assertNull(openStays(student).get(0).getEndDate());
        assertEquals(1L, occupancy(current));
    }

    @Test
    void directCreationCannotGiveAStudentASecondStay() {
        User student = fixtures.student(Gender.MALE);
        service.create(request(student, fixtures.room(2), now(), null));

        assertRefused("STUDENT_ALREADY_ASSIGNED",
                () -> service.create(request(student, fixtures.room(2), now(), null)));
    }

    @Test
    void extendingAStayCannotOverbookTheRoom() {
        BuildingNode room = fixtures.room(1);
        UUID first = service.create(request(fixtures.student(Gender.MALE), room, now(), now().plusDays(10))).getId();
        service.create(request(fixtures.student(Gender.MALE), room, now().plusDays(10), null));

        assertRefused("ROOM_FULL", () -> service.update(first,
                RoomAssignmentRequest.builder().endDate(now().plusDays(20)).build()));
    }

    @Test
    void endingAStayThroughUpdateReleasesTheBed() {
        BuildingNode room = fixtures.room(1);
        UUID stay = service.create(request(fixtures.student(Gender.MALE), room, now().minusDays(5), null)).getId();

        service.update(stay, RoomAssignmentRequest.builder().endDate(now().minusDays(1)).build());

        assertEquals(0L, occupancy(room));
    }

    @Test
    void reassigningBeforeABookingStartsDoesNotInvertItsDates() {
        User student = fixtures.student(Gender.MALE);
        BuildingNode booked = fixtures.room(1);
        BuildingNode current = fixtures.room(1);
        service.create(request(student, booked, now().plusDays(30), null));

        service.assignManual(request(student, current, now(), null));

        RoomAssignment booking = assignments.findByUser_Id(student.getId()).stream()
                .filter(stay -> stay.getRoomNode().getId().equals(booked.getId())).findFirst().orElseThrow();
        assertEquals(booking.getStartDate(), booking.getEndDate(), "a booking that never began is closed empty");
        assertEquals(0L, occupancy(booked));
    }

    @Test
    void aCancelledBookingDoesNotCountAsARoommate() {
        User booker = fixtures.student(Gender.FEMALE);
        BuildingNode room = fixtures.room(2);
        service.create(request(booker, room, now().plusDays(30), null));
        service.moveOutUser(booker.getId());

        service.assignManual(request(fixtures.student(Gender.MALE), room, now().minusDays(1), null));

        assertEquals(1L, occupancy(room));
    }

    @Test
    void editingARoomCannotOverwriteItsOccupancy() {
        BuildingNode room = fixtures.room(2);
        service.assignManual(request(fixtures.student(Gender.MALE), room, now(), null));
        entityManager.flush();

        buildingNodeService.update(room.getId(), BuildingNodeRequest.builder()
                .name("Renamed")
                .maxCapacity(2L)
                .currentOccupancy(0L)
                .status("AVAILABLE")
                .nodeTypeId(room.getNodeType().getId().toString())
                .parentId(room.getParent().getId().toString())
                .build());

        assertEquals(1L, occupancy(room));
    }

    private void assertRefused(String code, org.junit.jupiter.api.function.Executable action) {
        ValidationException refused = assertThrows(ValidationException.class, action);
        assertEquals(code, refused.getFieldErrors().get(0).rejectedValue());
    }

    private RoomAssignmentResponseDto autoAssign(User student) {
        entityManager.flush();
        return service.assignAuto(student.getId(), null, null, "test", null, null);
    }

    private void close(BuildingNode room) {
        room.setStatus("DISABLE");
        entityManager.flush();
    }

    private RoomAssignmentRequest request(User student, BuildingNode room, LocalDateTime start, LocalDateTime end) {
        entityManager.flush();
        return RoomAssignmentRequest.builder()
                .userId(student.getId())
                .roomNodeId(room.getId())
                .startDate(start)
                .endDate(end)
                .build();
    }

    private LocalDateTime now() {
        return LocalDateTime.now();
    }

    private List<RoomAssignment> openStays(User student) {
        return assignments.findByUser_Id(student.getId()).stream()
                .filter(stay -> stay.getEndDate() == null || stay.getEndDate().isAfter(LocalDateTime.now()))
                .toList();
    }

    /** Reads the stored counter, bypassing any copy held in the persistence context. */
    private long occupancy(BuildingNode room) {
        entityManager.flush();
        return jdbc.queryForObject("SELECT current_occupancy FROM building_nodes WHERE id = ?",
                Long.class, room.getId().toString());
    }
}
