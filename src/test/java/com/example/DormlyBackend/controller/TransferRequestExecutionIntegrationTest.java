package com.example.DormlyBackend.controller;

import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.entity.building.BuildingNode;
import com.example.DormlyBackend.entity.building.RoomAssignment;
import com.example.DormlyBackend.enums.Gender;
import com.example.DormlyBackend.repository.BuildingNodeRepository;
import com.example.DormlyBackend.repository.NodeTypeRepository;
import com.example.DormlyBackend.repository.RoleRepository;
import com.example.DormlyBackend.repository.RoomAssignmentRepository;
import com.example.DormlyBackend.repository.TransferRequestRepository;
import com.example.DormlyBackend.repository.UserRepository;
import com.example.DormlyBackend.support.RoomTestFixtures;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.example.DormlyBackend.support.RoomTestFixtures.as;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Approval and execution of room transfer requests, through the HTTP API.
 *
 * <p>Deliberately not {@code @Transactional}: the behaviour under test spans several transactions
 * (the decision commits before the move runs), which a test-managed transaction would hide.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TransferRequestExecutionIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired NodeTypeRepository nodeTypes;
    @Autowired BuildingNodeRepository nodes;
    @Autowired RoomAssignmentRepository assignments;
    @Autowired TransferRequestRepository transfers;

    private final ObjectMapper json = new ObjectMapper();
    private RoomTestFixtures fixtures;
    private User staff;

    @BeforeEach
    void setUp() {
        fixtures = new RoomTestFixtures(users, roles, nodeTypes, nodes);
        staff = fixtures.staff();
    }

    @Test
    void approvalWithTargetRoomMovesTheStudentAndKeepsHistory() throws Exception {
        User student = fixtures.student(Gender.FEMALE);
        BuildingNode source = fixtures.room(4);
        BuildingNode target = fixtures.room(2);
        LocalDateTime contractEnd = LocalDateTime.now().plusMonths(6).truncatedTo(ChronoUnit.SECONDS);
        assign(student, source, contractEnd);
        UUID request = submit(student);

        decide(request, "APPROVED", target.getId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.status").value("APPROVED"))
                .andExpect(jsonPath("$.result.executionStatus").value("MOVED"))
                .andExpect(jsonPath("$.result.toRoomId").value(target.getId().toString()))
                .andExpect(jsonPath("$.result.resultingAssignmentId").isNotEmpty())
                .andExpect(jsonPath("$.result.executedAt").isNotEmpty())
                .andExpect(jsonPath("$.result.failureCode").isEmpty());

        List<RoomAssignment> history = assignments.findByUser_Id(student.getId());
        assertEquals(2, history.size());
        RoomAssignment old = inRoom(history, source);
        RoomAssignment current = inRoom(history, target);
        assertEquals(current.getStartDate(), old.getEndDate(), "the stay ends where the new one starts");
        assertEquals(contractEnd, current.getEndDate(), "a transfer keeps the contract end date");
        assertEquals(0L, occupancy(source));
        assertEquals(1L, occupancy(target));
    }

    @Test
    void approvalIntoFullRoomIsRecordedAsFailedMove() throws Exception {
        User student = fixtures.student(Gender.FEMALE);
        BuildingNode source = fixtures.room(4);
        BuildingNode target = fixtures.room(1);
        assign(student, source, null);
        assign(fixtures.student(Gender.FEMALE), target, null);
        UUID request = submit(student);

        decide(request, "APPROVED", target.getId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.status").value("APPROVED"))
                .andExpect(jsonPath("$.result.executionStatus").value("FAILED"))
                .andExpect(jsonPath("$.result.failureCode").value("ROOM_FULL"))
                .andExpect(jsonPath("$.result.failureReason").isNotEmpty())
                .andExpect(jsonPath("$.result.toRoomId").value(target.getId().toString()))
                .andExpect(jsonPath("$.result.resultingAssignmentId").isEmpty());

        read(request)
                .andExpect(jsonPath("$.result.executionStatus").value("FAILED"))
                .andExpect(jsonPath("$.result.failureCode").value("ROOM_FULL"));
        RoomAssignment stay = assignments.findByUser_Id(student.getId()).get(0);
        assertEquals(source.getId(), stay.getRoomNode().getId());
        assertNull(stay.getEndDate(), "a failed move leaves the current stay untouched");
        assertEquals(1L, occupancy(source));
        assertEquals(1L, occupancy(target));
    }

    @Test
    void failedMoveCanBeRetriedAndNeverDuplicates() throws Exception {
        User student = fixtures.student(Gender.MALE);
        User occupant = fixtures.student(Gender.MALE);
        BuildingNode source = fixtures.room(4);
        BuildingNode target = fixtures.room(1);
        assign(student, source, null);
        assign(occupant, target, null);
        UUID request = submit(student);
        decide(request, "APPROVED", target.getId()).andExpect(jsonPath("$.result.executionStatus").value("FAILED"));
        moveOut(occupant);

        execute(request, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.executionStatus").value("MOVED"))
                .andExpect(jsonPath("$.result.failureCode").isEmpty());
        String assignmentId = body(read(request)).path("resultingAssignmentId").asText();
        execute(request, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.executionStatus").value("MOVED"))
                .andExpect(jsonPath("$.result.resultingAssignmentId").value(assignmentId));

        assertEquals(2, assignments.findByUser_Id(student.getId()).size());
        assertEquals(1L, occupancy(target));
        assertEquals(0L, occupancy(source));
    }

    @Test
    void retryMayChooseAnotherTargetRoom() throws Exception {
        User student = fixtures.student(Gender.MALE);
        BuildingNode source = fixtures.room(4);
        BuildingNode wrongGender = fixtures.room(2, Gender.FEMALE, "AVAILABLE");
        BuildingNode other = fixtures.room(2);
        assign(student, source, null);
        UUID request = submit(student);
        decide(request, "APPROVED", wrongGender.getId())
                .andExpect(jsonPath("$.result.failureCode").value("GENDER_NOT_ALLOWED"));

        execute(request, other.getId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.executionStatus").value("MOVED"))
                .andExpect(jsonPath("$.result.toRoomId").value(other.getId().toString()));
    }

    @Test
    void approvalWithoutTargetRoomWaitsForExecution() throws Exception {
        User student = fixtures.student(Gender.FEMALE);
        BuildingNode source = fixtures.room(4);
        BuildingNode target = fixtures.room(1);
        assign(student, source, null);
        UUID request = submit(student);

        decide(request, "APPROVED", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.status").value("APPROVED"))
                .andExpect(jsonPath("$.result.executionStatus").value("WAITING"))
                .andExpect(jsonPath("$.result.toRoomId").isEmpty());
        execute(request, null).andExpect(status().isBadRequest());

        execute(request, target.getId()).andExpect(jsonPath("$.result.executionStatus").value("MOVED"));
    }

    @Test
    void processedRequestCannotBeDecidedAgainOrDeleted() throws Exception {
        User student = fixtures.student(Gender.FEMALE);
        assign(student, fixtures.room(4), null);
        UUID request = submit(student);
        decide(request, "REJECTED", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.executionStatus").isEmpty());

        decide(request, "APPROVED", fixtures.room(1).getId()).andExpect(status().isConflict());
        mvc.perform(delete("/api/transfer-request/{id}", request).with(as(staff))).andExpect(status().isConflict());
        execute(request, fixtures.room(1).getId()).andExpect(status().isConflict());

        read(request).andExpect(jsonPath("$.result.status").value("REJECTED"));
        assertEquals(1, assignments.findByUser_Id(student.getId()).size());
    }

    @Test
    void decisionMustBeApproveOrReject() throws Exception {
        User student = fixtures.student(Gender.FEMALE);
        assign(student, fixtures.room(4), null);
        UUID request = submit(student);

        decide(request, "PENDING", null).andExpect(status().isBadRequest());
        mvc.perform(patch("/api/transfer-request/{id}/status", request).with(as(staff))
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
    }

    @Test
    void unknownTargetRoomLeavesTheRequestPending() throws Exception {
        User student = fixtures.student(Gender.FEMALE);
        assign(student, fixtures.room(4), null);
        UUID request = submit(student);

        decide(request, "APPROVED", UUID.randomUUID()).andExpect(status().isNotFound());

        read(request).andExpect(jsonPath("$.result.status").value("PENDING"));
    }

    @Test
    void studentWhoAlreadyLeftTheSourceRoomIsNotMoved() throws Exception {
        User student = fixtures.student(Gender.FEMALE);
        BuildingNode target = fixtures.room(1);
        assign(student, fixtures.room(4), null);
        UUID request = submit(student);
        moveOut(student);

        decide(request, "APPROVED", target.getId())
                .andExpect(jsonPath("$.result.executionStatus").value("FAILED"))
                .andExpect(jsonPath("$.result.failureCode").value("STUDENT_NOT_IN_SOURCE_ROOM"));
        assertEquals(0L, occupancy(target));
    }

    @Test
    void studentCannotExecuteTransfer() throws Exception {
        User student = fixtures.student(Gender.FEMALE);
        assign(student, fixtures.room(4), null);
        UUID request = submit(student);
        decide(request, "APPROVED", null);

        mvc.perform(post("/api/transfer-request/{id}/execute", request).with(as(student)))
                .andExpect(status().isForbidden());
    }

    @Test
    void concurrentDecisionsAndRetriesMoveTheStudentOnce() throws Exception {
        User student = fixtures.student(Gender.FEMALE);
        BuildingNode source = fixtures.room(4);
        BuildingNode target = fixtures.room(4);
        assign(student, source, null);
        UUID request = submit(student);

        List<Integer> decisions = inParallel(8, () ->
                decide(request, "APPROVED", target.getId()).andReturn().getResponse().getStatus());
        assertEquals(1, decisions.stream().filter(code -> code == 200).count(), decisions.toString());
        assertEquals(7, decisions.stream().filter(code -> code == 409).count(), decisions.toString());

        List<Integer> retries = inParallel(8, () ->
                execute(request, null).andReturn().getResponse().getStatus());
        assertEquals(8, retries.stream().filter(code -> code == 200).count(), retries.toString());

        assertEquals(2, assignments.findByUser_Id(student.getId()).size());
        assertEquals(1L, occupancy(target));
        assertEquals(0L, occupancy(source));
    }

    @Test
    void concurrentExecutionsOfAWaitingTransferCreateOneStay() throws Exception {
        User student = fixtures.student(Gender.FEMALE);
        BuildingNode target = fixtures.room(4);
        assign(student, fixtures.room(4), null);
        UUID request = submit(student);
        decide(request, "APPROVED", null);

        List<Integer> codes = inParallel(8, () ->
                execute(request, target.getId()).andReturn().getResponse().getStatus());

        assertEquals(8, codes.stream().filter(code -> code == 200).count(), codes.toString());
        assertEquals(2, assignments.findByUser_Id(student.getId()).size());
        assertEquals(1L, occupancy(target));
    }

    private <T> List<T> inParallel(int threads, java.util.concurrent.Callable<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private void assign(User student, BuildingNode room, LocalDateTime end) throws Exception {
        var payload = json.createObjectNode()
                .put("userId", student.getId().toString())
                .put("roomNodeId", room.getId().toString())
                .put("startDate", LocalDateTime.now().minusDays(30).toString());
        if (end != null) {
            payload.put("endDate", end.toString());
        }
        mvc.perform(post("/api/room-assignments/assign-manual").with(as(staff))
                .contentType(MediaType.APPLICATION_JSON).content(payload.toString())).andExpect(status().isOk());
    }

    private void moveOut(User student) throws Exception {
        mvc.perform(post("/api/room-assignments/move-out").with(as(staff))
                .param("userId", student.getId().toString())).andExpect(status().isOk());
    }

    private UUID submit(User student) throws Exception {
        mvc.perform(post("/api/transfer-request").with(as(student))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"closer to campus\"}"))
                .andExpect(status().isOk());
        return transfers.findAll().stream()
                .filter(request -> request.getUser().getId().equals(student.getId()))
                .findFirst().orElseThrow().getId();
    }

    private ResultActions decide(UUID request, String decision, UUID toRoom) throws Exception {
        var payload = json.createObjectNode().put("status", decision);
        if (toRoom != null) {
            payload.put("toRoomId", toRoom.toString());
        }
        return mvc.perform(patch("/api/transfer-request/{id}/status", request).with(as(staff))
                .contentType(MediaType.APPLICATION_JSON).content(payload.toString()));
    }

    private ResultActions execute(UUID request, UUID toRoom) throws Exception {
        var call = post("/api/transfer-request/{id}/execute", request).with(as(staff));
        if (toRoom != null) {
            call.contentType(MediaType.APPLICATION_JSON).content("{\"toRoomId\":\"" + toRoom + "\"}");
        }
        return mvc.perform(call);
    }

    private ResultActions read(UUID request) throws Exception {
        return mvc.perform(get("/api/transfer-request/{id}", request).with(as(staff))).andExpect(status().isOk());
    }

    private JsonNode body(ResultActions response) throws Exception {
        JsonNode result = json.readTree(response.andReturn().getResponse().getContentAsString()).path("result");
        assertNotNull(result);
        return result;
    }

    private RoomAssignment inRoom(List<RoomAssignment> history, BuildingNode room) {
        return history.stream().filter(stay -> stay.getRoomNode().getId().equals(room.getId()))
                .findFirst().orElseThrow();
    }

    private long occupancy(BuildingNode room) {
        return nodes.findById(room.getId()).orElseThrow().getCurrentOccupancy();
    }
}
