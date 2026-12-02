package com.example.DormlyBackend.dto.response;

import java.time.LocalDateTime;
import java.util.Set;

public record MyProfileResponseDto(
        String id,
        String fullName,
        String email,
        String phoneNumber,
        LocalDateTime dateOfBirth,
        String gender,
        String avatar,
        Boolean isActive,
        Set<String> roles,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public MyProfileResponseDto(UserResponseDto user) {
        this(user.getId(), user.getFullName(), user.getEmail(), user.getPhoneNumber(),
                user.getDateOfBirth(), user.getGender(), user.getAvatar(), user.getIsActive(),
                user.getRoles(), user.getCreatedAt(), user.getUpdatedAt());
    }
}
