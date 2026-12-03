package com.example.DormlyBackend.dto.response;

import com.example.DormlyBackend.enums.InboxNotificationType;
import com.example.DormlyBackend.incident.IncidentApi.Kind;
import com.example.DormlyBackend.incident.IncidentApi.Status;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.UUID;

/** Entries from all notification sources, with incident-only fields on public incident notices. */
public sealed interface InboxNotificationResponseDto {

    record General(String id, InboxNotificationType type, String title, String message,
                   Instant createdAt) implements InboxNotificationResponseDto {}

    record Incident(String id, InboxNotificationType type, String title, String message,
                    Instant createdAt, UUID incidentId, String incidentCode, Status status, Kind kind,
                    @JsonInclude(JsonInclude.Include.ALWAYS) Instant readAt) implements InboxNotificationResponseDto {}
}
