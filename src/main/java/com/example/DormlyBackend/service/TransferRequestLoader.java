package com.example.DormlyBackend.service;

import com.example.DormlyBackend.entity.building.BuildingNode;
import com.example.DormlyBackend.entity.building.TransferRequest;
import com.example.DormlyBackend.exception.code.ErrorCode;
import com.example.DormlyBackend.exception.factory.ExceptionFactory;
import com.example.DormlyBackend.repository.BuildingNodeRepository;
import com.example.DormlyBackend.repository.TransferRequestRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Shared lookups of the transfer review and execution services. */
@Component
@RequiredArgsConstructor
class TransferRequestLoader {

    private final TransferRequestRepository transferRequestRepository;
    private final BuildingNodeRepository buildingNodeRepository;
    private final EntityManager entityManager;

    /**
     * Row-locks the request until the transaction ends and returns its committed state, even when an
     * earlier transaction of the same web request left a copy in the persistence context.
     *
     * @throws com.example.DormlyBackend.exception.model.ResourceNotFoundException unknown id
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public TransferRequest lock(UUID id) {
        TransferRequest request = find(id);
        entityManager.refresh(request, LockModeType.PESSIMISTIC_WRITE);
        return request;
    }

    /** @throws com.example.DormlyBackend.exception.model.ResourceNotFoundException unknown id */
    public TransferRequest find(UUID id) {
        return transferRequestRepository.findById(id)
                .orElseThrow(() -> ExceptionFactory.notFound(ErrorCode.RESOURCE_NOT_FOUND, "TransferRequest", id));
    }

    /** @throws com.example.DormlyBackend.exception.model.ResourceNotFoundException unknown id */
    public BuildingNode findRoom(UUID id) {
        return buildingNodeRepository.findById(id)
                .orElseThrow(() -> ExceptionFactory.notFound(ErrorCode.RESOURCE_NOT_FOUND, "BuildingNode", id));
    }
}
