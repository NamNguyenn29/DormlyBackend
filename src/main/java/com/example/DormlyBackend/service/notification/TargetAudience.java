package com.example.DormlyBackend.service.notification;

/**
 * One message an outbox event owes.
 *
 * @param recipient email address of the receiving user
 * @param channel   delivery channel, {@code EMAIL} or {@code WEBSOCKET}
 * @param kind      message kind, part of the delivery's de-duplication key
 */
public record TargetAudience(String recipient, String channel, String kind) {
}
