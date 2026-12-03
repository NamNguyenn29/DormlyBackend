package com.example.DormlyBackend.dto.response;

/**
 * What a student may know about a person sharing their room.
 *
 * @param avatar photo URL, null when the person has none
 */
public record RoommateResponseDto(String fullName, String avatar) {
}
