package com.example.DormlyBackend.service;

import com.example.DormlyBackend.dto.request.RoomAssignmentRequest;
import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.entity.building.BuildingNode;
import com.example.DormlyBackend.enums.Gender;
import com.example.DormlyBackend.exception.model.ValidationException;
import com.example.DormlyBackend.repository.BuildingNodeRepository;
import com.example.DormlyBackend.repository.NodeTypeRepository;
import com.example.DormlyBackend.repository.RoleRepository;
import com.example.DormlyBackend.repository.RoomAssignmentRepository;
import com.example.DormlyBackend.repository.UserRepository;
import com.example.DormlyBackend.support.RoomTestFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Simultaneous assignment requests against the real database. Not transactional: every request must
 * run and commit in its own transaction, as separate HTTP calls do.
 */
@SpringBootTest
@ActiveProfiles("test")
class RoomAssignmentConcurrencyIntegrationTest {

    private static final int REQUESTS = 8;
    private static final int REPETITIONS = 3;

    @Autowired RoomAssignmentService service;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired NodeTypeRepository nodeTypes;
    @Autowired BuildingNodeRepository nodes;
    @Autowired RoomAssignmentRepository assignments;

    private RoomTestFixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new RoomTestFixtures(users, roles, nodeTypes, nodes);
    }

    @RepeatedTest(REPETITIONS)
    void oneFreeBedGoesToExactlyOneOfManyRequests() throws Exception {
        BuildingNode room = fixtures.room(1);
        List<User> students = new ArrayList<>();
        for (int i = 0; i < REQUESTS; i++) {
            students.add(fixtures.student(Gender.FEMALE));
        }

        int accepted = acceptedInParallel(i -> service.assignManual(request(students.get(i), room)));

        assertEquals(1, accepted);
        assertEquals(1, assignments.findActiveByRoomId(room.getId()).size());
        assertEquals(1L, nodes.findById(room.getId()).orElseThrow().getCurrentOccupancy());
    }

    @RepeatedTest(REPETITIONS)
    void oneStudentNeverEndsUpInTwoRooms() throws Exception {
        User student = fixtures.student(Gender.MALE);
        List<BuildingNode> rooms = new ArrayList<>();
        for (int i = 0; i < REQUESTS; i++) {
            rooms.add(fixtures.room(1));
        }

        acceptedInParallel(i -> service.assignManual(request(student, rooms.get(i))));

        long openStays = assignments.findByUser_Id(student.getId()).stream()
                .filter(stay -> stay.getEndDate() == null)
                .count();
        long occupiedBeds = rooms.stream()
                .mapToLong(room -> nodes.findById(room.getId()).orElseThrow().getCurrentOccupancy())
                .sum();
        assertEquals(1L, openStays);
        assertEquals(1L, occupiedBeds);
    }

    private RoomAssignmentRequest request(User student, BuildingNode room) {
        return RoomAssignmentRequest.builder()
                .userId(student.getId())
                .roomNodeId(room.getId())
                .startDate(LocalDateTime.now())
                .build();
    }

    /** Runs {@code call} on all threads at once; a refusal by a hard condition counts as not accepted. */
    private int acceptedInParallel(java.util.function.IntConsumer call) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(REQUESTS);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < REQUESTS; i++) {
                int index = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    call.accept(index);
                    return null;
                }));
            }
            start.countDown();
            int accepted = 0;
            for (Future<?> future : futures) {
                try {
                    future.get(60, TimeUnit.SECONDS);
                    accepted++;
                } catch (ExecutionException e) {
                    if (!(e.getCause() instanceof ValidationException)) {
                        throw e;
                    }
                }
            }
            return accepted;
        } finally {
            pool.shutdownNow();
        }
    }
}
