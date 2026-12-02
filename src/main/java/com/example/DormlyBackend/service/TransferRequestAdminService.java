package com.example.DormlyBackend.service;

import com.example.DormlyBackend.dto.request.TransferRequestStatusUpdateRequest;
import com.example.DormlyBackend.dto.response.TransferRequestResponseDto;
import com.example.DormlyBackend.entity.building.BuildingNode;
import com.example.DormlyBackend.entity.building.TransferRequest;
import com.example.DormlyBackend.enums.TransferExecutionStatus;
import com.example.DormlyBackend.enums.TransferRequestStatus;
import com.example.DormlyBackend.exception.code.ErrorCode;
import com.example.DormlyBackend.exception.factory.ExceptionFactory;
import com.example.DormlyBackend.exception.model.ValidationException;
import com.example.DormlyBackend.repository.TransferRequestRepository;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * Staff review of transfer requests. A request is decided exactly once; the decision commits on its
 * own, and moving the student is a separate step ({@link TransferExecutionService}) whose failure
 * never undoes the approval.
 */
@Service
@RequiredArgsConstructor
public class TransferRequestAdminService {

    private final TransferRequestRepository transferRequestRepository;
    private final TransferRequestLoader loader;
    private final TransferExecutionService executionService;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<TransferRequestResponseDto> listAll() {
        return transferRequestRepository.findAll().stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public TransferRequestResponseDto getById(UUID id) {
        return toDto(loader.find(id));
    }

    /**
     * Removes a request nobody has decided yet; decided requests are kept as the record of what
     * happened.
     *
     * @throws com.example.DormlyBackend.exception.model.BusinessException {@code
     *         TRANSFER_ALREADY_PROCESSED} when it was approved or rejected
     */
    @Transactional
    public void deleteById(UUID id) {
        TransferRequest request = loader.lock(id);
        requirePending(request);
        transferRequestRepository.delete(request);
    }

    /**
     * Approves or rejects a pending request. An approval naming a target room is executed at once;
     * without one it stays {@code WAITING} until {@link #execute}. A refused move is not an error:
     * the result is approved with execution status {@code FAILED} and the reason.
     *
     * @param request decision {@code APPROVED} or {@code REJECTED}; {@code toRoomId} is optional and
     *                ignored for a rejection
     * @throws ValidationException when the decision is {@code PENDING}
     * @throws com.example.DormlyBackend.exception.model.BusinessException {@code
     *         TRANSFER_ALREADY_PROCESSED} when already decided
     * @throws com.example.DormlyBackend.exception.model.ResourceNotFoundException unknown request or
     *         target room; nothing is changed
     */
    public TransferRequestResponseDto updateStatus(UUID id, TransferRequestStatusUpdateRequest request,
                                                   String reviewerEmail) {
        TransferRequestStatus decision = request.getStatus();
        if (decision == TransferRequestStatus.PENDING) {
            throw ExceptionFactory.validation(List.of(new ValidationException.FieldError(
                    "status", "status must be APPROVED or REJECTED", decision.name())));
        }
        boolean approved = decision == TransferRequestStatus.APPROVED;
        UUID toRoomId = approved ? request.getToRoomId() : null;

        transactionTemplate.executeWithoutResult(tx -> {
            TransferRequest transfer = loader.lock(id);
            requirePending(transfer);
            if (toRoomId != null) {
                transfer.setToRoom(loader.findRoom(toRoomId));
            }
            transfer.setStatus(decision);
            transfer.setExecutionStatus(approved ? TransferExecutionStatus.WAITING : null);
            transfer.setReviewNote(request.getReviewNote());
            transfer.setReviewedBy(reviewerEmail);
            transfer.setReviewedAt(LocalDateTime.ofInstant(clock.instant(), ZoneId.systemDefault()));
        });
        if (toRoomId != null) {
            executionService.execute(id, null, reviewerEmail);
        }
        return read(id);
    }

    /**
     * Executes or retries an approved request, see {@link TransferExecutionService}.
     *
     * @param toRoomId target replacing the stored one, or null to keep it
     */
    public TransferRequestResponseDto execute(UUID id, UUID toRoomId, String actor) {
        executionService.execute(id, toRoomId, actor);
        return read(id);
    }

    private TransferRequestResponseDto read(UUID id) {
        return transactionTemplate.execute(tx -> toDto(loader.find(id)));
    }

    private void requirePending(TransferRequest request) {
        if (request.getStatus() != TransferRequestStatus.PENDING) {
            throw ExceptionFactory.business(ErrorCode.TRANSFER_ALREADY_PROCESSED);
        }
    }

    private TransferRequestResponseDto toDto(TransferRequest tr) {
        TransferRequestResponseDto dto = new TransferRequestResponseDto();
        dto.setId(tr.getId());
        dto.setUserId(tr.getUser() != null ? tr.getUser().getId() : null);
        dto.setFromRoomId(tr.getFromRoom() != null ? tr.getFromRoom().getId() : null);
        BuildingNode toRoom = tr.getToRoom();
        dto.setToRoomId(toRoom != null ? toRoom.getId() : null);
        dto.setReason(tr.getReason());
        dto.setStatus(tr.getStatus());
        dto.setReviewedBy(tr.getReviewedBy());
        dto.setReviewedAt(tr.getReviewedAt());
        dto.setReviewNote(tr.getReviewNote());
        dto.setCreatedAt(tr.getAuditMetaData().getCreatedAt());
        dto.setExecutionStatus(tr.getExecutionStatus());
        dto.setFailureCode(tr.getFailureCode());
        dto.setFailureReason(tr.getFailureReason());
        dto.setExecutedAt(tr.getExecutedAt());
        dto.setResultingAssignmentId(tr.getResultingAssignmentId());
        return dto;
    }
}
