package com.example.DormlyBackend.incident;

import java.time.Instant;
import java.util.UUID;

import static com.example.DormlyBackend.incident.IncidentApi.*;

record Incident(UUID id, String code, Type type, Severity severity, Status status, String title, String workaround,
                UUID ownerId, Instant detectedAt, Instant nextUpdateDueAt, Instant estimatedRestoreAt,
                Instant restoredAt, Instant cancelledAt, long version, Instant createdAt) {

    boolean overdue(Instant now) {
        return status.isOpen() && now.isAfter(nextUpdateDueAt);
    }
}
