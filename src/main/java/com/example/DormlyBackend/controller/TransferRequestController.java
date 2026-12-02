package com.example.DormlyBackend.controller;

import com.example.DormlyBackend.configuration.security.UserPrincipal;
import com.example.DormlyBackend.dto.request.RoomTransferRequest;
import com.example.DormlyBackend.dto.request.TransferExecutionRequest;
import com.example.DormlyBackend.dto.request.TransferRequestStatusUpdateRequest;
import com.example.DormlyBackend.dto.response.ApiResponse;
import com.example.DormlyBackend.dto.response.TransferRequestResponseDto;
import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.enums.TransferExecutionStatus;
import com.example.DormlyBackend.service.RoomTransferRequestMeService;
import com.example.DormlyBackend.service.TransferRequestAdminService;
import com.example.DormlyBackend.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
@Slf4j
@RequestMapping("/api/transfer-request")
public class TransferRequestController {

    private final RoomTransferRequestMeService roomTransferRequestMeService;
    private final TransferRequestAdminService transferRequestAdminService;
    private final UserService userService;
    private final com.example.DormlyBackend.policy.InvoiceAccessPolicy invoiceAccessPolicy;

    /**
     * User submit request.
     * User cannot choose the room to move.
     */
    @PostMapping()
    public ApiResponse<Void> submit(@RequestBody @Valid RoomTransferRequest request) {
        UUID userId = currentUserId();

        roomTransferRequestMeService.submit(userId, request.getReason());

        return ApiResponse.<Void>builder()
                .message("Room transfer request submitted successfully")
                .result(null)
                .build();
    }

    /**
     * Admin endpoints
     */
    @PreAuthorize("hasAnyRole('ADMIN','STAFF','USER')")
    @GetMapping()
    public ApiResponse<List<TransferRequestResponseDto>> listAll() {
        return ApiResponse.<List<TransferRequestResponseDto>>builder()
                .message("List transfer requests successfully")
                .result(transferRequestAdminService.listAll().stream()
                        .filter(item -> invoiceAccessPolicy.canViewOwner(item.getUserId(), currentUserId(), isOperator())).toList())
                .build();
    }

    @PreAuthorize("hasAnyRole('ADMIN','STAFF','USER')")
    @GetMapping("{id}")
    public ApiResponse<TransferRequestResponseDto> getById(@PathVariable UUID id) {
        TransferRequestResponseDto result = transferRequestAdminService.getById(id);
        if (!invoiceAccessPolicy.canViewOwner(result.getUserId(), currentUserId(), isOperator())) {
            throw new AccessDeniedException("Access denied");
        }
        return ApiResponse.<TransferRequestResponseDto>builder()
                .message("Get transfer request successfully")
                .result(result)
                .build();
    }

    @PreAuthorize("hasAnyRole('ADMIN','STAFF')")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> deleteById(@PathVariable UUID id) {
        transferRequestAdminService.deleteById(id);
        return ApiResponse.<Void>builder()
                .message("Delete transfer request successfully")
                .result(null)
                .build();
    }

    @PreAuthorize("hasAnyRole('ADMIN','STAFF')")
    @PatchMapping("{id}/status")
    public ApiResponse<TransferRequestResponseDto> updateStatus(
            @PathVariable UUID id,
            @RequestBody @Valid TransferRequestStatusUpdateRequest request) {

        String reviewerEmail = currentUserEmail();
        return transferResponse("Update transfer request status successfully",
                transferRequestAdminService.updateStatus(id, request, reviewerEmail));
    }

    /**
     * Carries out an approved transfer that is waiting or has failed. Safe to repeat: once the student
     * has moved, further calls return the same result.
     */
    @PreAuthorize("hasAnyRole('ADMIN','STAFF')")
    @PostMapping("{id}/execute")
    public ApiResponse<TransferRequestResponseDto> execute(
            @PathVariable UUID id,
            @RequestBody(required = false) TransferExecutionRequest request) {

        UUID toRoomId = request != null ? request.getToRoomId() : null;
        return transferResponse("Transfer request executed",
                transferRequestAdminService.execute(id, toRoomId, currentUserEmail()));
    }

    private ApiResponse<TransferRequestResponseDto> transferResponse(String successMessage,
                                                                     TransferRequestResponseDto result) {
        boolean moveFailed = result.getExecutionStatus() == TransferExecutionStatus.FAILED;
        return ApiResponse.<TransferRequestResponseDto>builder()
                .message(moveFailed ? "Transfer request approved, but the student was not moved" : successMessage)
                .result(result)
                .build();
    }

    private boolean isOperator() {
        return invoiceAccessPolicy.isOperator(SecurityContextHolder.getContext().getAuthentication());
    }

    private UUID currentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        Object principal = auth.getPrincipal();
        if (principal instanceof UserPrincipal up) {
            return up.getId();
        }
        throw new IllegalStateException("Unsupported principal type: " + principal);
    }

    private String currentUserEmail() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        Object principal = auth.getPrincipal();
        if (principal instanceof UserPrincipal up) {
            return userService.getById(up.getId()).getEmail();
        }
        return null;
    }
}
