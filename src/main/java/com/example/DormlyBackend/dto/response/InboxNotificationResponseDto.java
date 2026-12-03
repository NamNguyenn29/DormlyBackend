package com.example.DormlyBackend.dto.response;

import com.example.DormlyBackend.enums.InboxNotificationType;

import java.time.Instant;

/**
 * One entry of a user's inbox. The shape is not tied to how a notice was produced, so other sources
 * can join the same list by adding fields and types.
 *
 * @param id        opaque, stable identifier
 * @param title     null when the sender gave no subject
 * @param message   null when the sender gave no text
 * @param createdAt UTC instant the notice was queued
 */
public record InboxNotificationResponseDto(
        String id,
        InboxNotificationType type,
        String title,
        String message,
        Instant createdAt) {
}
