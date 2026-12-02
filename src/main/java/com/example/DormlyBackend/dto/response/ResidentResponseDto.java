package com.example.DormlyBackend.dto.response;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * One entry of the resident directory: what the operating screens need to identify and contact a
 * resident. Deliberately carries no roles, credentials or other account data.
 *
 * @param phoneNumber null when not recorded
 * @param dateOfBirth null when not recorded
 * @param studentCode null when the resident has no student profile
 * @param isActive    false while the account is not activated or is locked
 * @param createdAt   when the account was created; may be null for seeded accounts
 */
public record ResidentResponseDto(
        UUID id,
        String fullName,
        String email,
        String phoneNumber,
        LocalDateTime dateOfBirth,
        String studentCode,
        boolean isActive,
        LocalDateTime createdAt) {
}
