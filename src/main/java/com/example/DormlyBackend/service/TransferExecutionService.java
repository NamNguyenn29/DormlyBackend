package com.example.DormlyBackend.service;

import com.example.DormlyBackend.dto.request.RoomAssignmentRequest;
import com.example.DormlyBackend.entity.building.BuildingNode;
import com.example.DormlyBackend.entity.building.RoomAssignment;
import com.example.DormlyBackend.entity.building.TransferRequest;
import com.example.DormlyBackend.enums.PlacementFailureCode;
import com.example.DormlyBackend.enums.TransferExecutionStatus;
import com.example.DormlyBackend.enums.TransferRequestStatus;
import com.example.DormlyBackend.exception.code.ErrorCode;
import com.example.DormlyBackend.exception.factory.ExceptionFactory;
import com.example.DormlyBackend.exception.model.BaseException;
import com.example.DormlyBackend.repository.RoomAssignmentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Carries out approved transfer requests.
 *
 * <p>An attempt runs in its own transaction, under {@link RoomOccupancyLock} and a lock on the
 * request, so concurrent or repeated calls move the student at most once. Its outcome is recorded on
 * the request:
 * <ul>
 *   <li>{@code MOVED}: the student's stay in the source room ended and one in the target room began,
 *       keeping the previous end date. Also recorded, without a new stay, when staff had already
 *       placed the student in the target room.</li>
 *   <li>{@code FAILED}: nothing about the stays changed. The student must still be in the source room
 *       and the target must satisfy every mandatory condition.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Slf4j
class TransferExecutionService {

    private final TransferRequestLoader loader;
    private final RoomAssignmentService roomAssignmentService;
    private final RoomAssignmentRepository roomAssignmentRepository;
    private final RoomOccupancyLock occupancyLock;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    /**
     * Must be called outside a transaction, so that a failed attempt can still be recorded.
     *
     * @param toRoomId target replacing the stored one, or null to keep it
     * @param actor    recorded on the new assignment
     * @throws com.example.DormlyBackend.exception.model.BusinessException when the request is not
     *         approved, has no target room, or already moved the student somewhere else
     * @throws com.example.DormlyBackend.exception.model.ResourceNotFoundException unknown request or room
     */
    void execute(UUID id, UUID toRoomId, String actor) {
        try {
            transactionTemplate.executeWithoutResult(tx -> attempt(id, toRoomId, actor));
        } catch (BaseException e) {
            if (e.getErrorCode() != ErrorCode.ROOM_ALLOCATION_BUSY
                    || !recordInterruption(id, toRoomId, PlacementFailureCode.ALLOCATION_BUSY)) {
                throw e;
            }
        } catch (RuntimeException e) {
            log.error("Transfer request {} could not be executed", id, e);
            if (!recordInterruption(id, toRoomId, PlacementFailureCode.UNEXPECTED_ERROR)) {
                throw e;
            }
        }
    }

    private void attempt(UUID id, UUID toRoomId, String actor) {
        occupancyLock.acquire();
        TransferRequest request = loader.lock(id);
        if (request.getStatus() != TransferRequestStatus.APPROVED) {
            throw ExceptionFactory.business(ErrorCode.TRANSFER_NOT_APPROVED);
        }
        if (request.getExecutionStatus() == TransferExecutionStatus.MOVED) {
            if (toRoomId != null && !toRoomId.equals(request.getToRoom().getId())) {
                throw ExceptionFactory.business(ErrorCode.TRANSFER_ALREADY_MOVED);
            }
            return;
        }
        BuildingNode target = toRoomId != null ? loader.findRoom(toRoomId) : request.getToRoom();
        if (target == null) {
            throw ExceptionFactory.business(ErrorCode.TRANSFER_TARGET_REQUIRED);
        }
        request.setToRoom(target);
        move(request, target.getId(), actor);
    }

    private void move(TransferRequest request, UUID targetId, String actor) {
        UUID userId = request.getUser().getId();
        UUID sourceId = request.getFromRoom().getId();
        if (targetId.equals(sourceId)) {
            fail(request, PlacementFailureCode.SAME_ROOM);
            return;
        }
        LocalDateTime now = now();
        List<RoomAssignment> stays = roomAssignmentRepository.findCurrentByUserIdAt(userId, now);
        Optional<RoomAssignment> source = stayIn(stays, sourceId);
        if (source.isEmpty()) {
            stayIn(stays, targetId).ifPresentOrElse(
                    stay -> succeed(request, stay.getId()),
                    () -> fail(request, PlacementFailureCode.STUDENT_NOT_IN_SOURCE_ROOM));
            return;
        }
        LocalDateTime start = source.get().getStartDate().isAfter(now) ? source.get().getStartDate() : now;
        LocalDateTime end = source.get().getEndDate();
        Optional<PlacementFailureCode> refusal = roomAssignmentService.findRefusal(userId, targetId, start, end);
        if (refusal.isPresent()) {
            fail(request, refusal.get());
            return;
        }
        succeed(request, roomAssignmentService.assignManual(RoomAssignmentRequest.builder()
                .userId(userId)
                .roomNodeId(targetId)
                .startDate(start)
                .endDate(end)
                .assignedBy(actor)
                .notes("Room transfer request " + request.getId())
                .build()).getId());
    }

    /**
     * Records why an attempt was rolled back, unless the request no longer waits to be executed.
     *
     * @return false when nothing was recorded, so the caller must report the original error
     */
    private boolean recordInterruption(UUID id, UUID toRoomId, PlacementFailureCode code) {
        return Boolean.TRUE.equals(transactionTemplate.execute(tx -> {
            TransferRequest request = loader.lock(id);
            if (request.getStatus() != TransferRequestStatus.APPROVED
                    || request.getExecutionStatus() == TransferExecutionStatus.MOVED) {
                return false;
            }
            if (toRoomId != null) {
                request.setToRoom(loader.findRoom(toRoomId));
            }
            fail(request, code);
            return true;
        }));
    }

    private Optional<RoomAssignment> stayIn(List<RoomAssignment> stays, UUID roomId) {
        return stays.stream().filter(stay -> stay.getRoomNode().getId().equals(roomId)).findFirst();
    }

    private void succeed(TransferRequest request, UUID assignmentId) {
        request.setExecutionStatus(TransferExecutionStatus.MOVED);
        request.setResultingAssignmentId(assignmentId);
        request.setFailureCode(null);
        request.setFailureReason(null);
        request.setExecutedAt(now());
    }

    private void fail(TransferRequest request, PlacementFailureCode code) {
        request.setExecutionStatus(TransferExecutionStatus.FAILED);
        request.setFailureCode(code);
        request.setFailureReason(code.getMessage());
        request.setExecutedAt(now());
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneId.systemDefault());
    }
}
