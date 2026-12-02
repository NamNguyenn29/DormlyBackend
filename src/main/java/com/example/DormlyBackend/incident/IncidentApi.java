package com.example.DormlyBackend.incident;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class IncidentApi {
    private IncidentApi() {}

    public enum Type { ELECTRICITY, WATER, WIFI }
    public enum Severity { LOW, MEDIUM, HIGH }
    public enum Visibility { PUBLIC, INTERNAL }
    public enum Status {
        INVESTIGATING, IN_PROGRESS, RESTORED, CANCELLED;

        public boolean isOpen() {
            return this == INVESTIGATING || this == IN_PROGRESS;
        }
    }

    public enum Kind {
        OPENED, PROGRESS, STATUS_CHANGED, AREA_CHANGED, RESTORED, REOPENED, CANCELLED, DETAILS_CHANGED, INTERNAL_NOTE;

        public boolean includesPreviousRecipients() {
            return this == AREA_CHANGED || this == RESTORED || this == REOPENED || this == CANCELLED;
        }
    }

    public enum Action {
        POST_UPDATE, ADD_INTERNAL_NOTE, START_PROGRESS, RESTORE, CANCEL, REOPEN, CHANGE_AREAS, EDIT_DETAILS, LINK_TICKETS
    }

    public record Open(Type type, Severity severity, String title, List<UUID> areaNodeIds, UUID ownerId,
                       Instant detectedAt, String message, String workaround, Instant nextUpdateDueAt,
                       Instant estimatedRestoreAt) {}

    public record PostUpdate(Long expectedVersion, Visibility visibility, String message, Instant nextUpdateDueAt,
                             Instant estimatedRestoreAt, String workaround) {}

    public record ChangeStatus(Long expectedVersion, Status targetStatus, String message, Instant nextUpdateDueAt,
                               Instant estimatedRestoreAt, String workaround) {}

    public record ChangeAreas(Long expectedVersion, List<UUID> areaNodeIds, String message, Instant nextUpdateDueAt,
                              Instant estimatedRestoreAt, String workaround) {}

    public record EditDetails(Long expectedVersion, UUID ownerId, Severity severity, String title, String reason) {}
    public record PreviewRequest(List<UUID> areaNodeIds) {}
    public record Preview(List<Area> areas, long roomCount, int recipientCount) {}

    public enum StudentState { ACTIVE, ENDED }
    public enum DeliveryChannel { IN_APP, EMAIL }
    public enum DeliveryStatus { PENDING, SENDING, SENT, RETRY_SCHEDULED, FAILED, SKIPPED }
    public record Delivery(UUID userId, String fullName, String roomName, long updateSequence,
                           DeliveryChannel channel, DeliveryStatus status, int attempts, String lastError, Instant sentAt) {}

    public record MySummary(UUID id, String code, Type type, Status status, String title, List<Area> areas,
                            Instant nextUpdateDueAt, boolean updateOverdue, Instant estimatedRestoreAt,
                            boolean affectsMyRoom) {}

    public record MyDetail(UUID id, String code, Type type, Severity severity, Status status, String title,
                           String workaround, List<Area> areas, String contactName, Instant createdAt,
                           Instant nextUpdateDueAt, boolean updateOverdue, Instant estimatedRestoreAt,
                           Instant restoredAt, Instant cancelledAt, boolean affectsMyRoom,
                           List<IncidentLinks.OwnTicket> myLinkedTickets, List<PublicUpdate> updates) {}

    public record PublicUpdate(UUID id, long sequence, Kind kind, String message, Status toStatus, Instant occurredAt) {}

    public record Area(UUID nodeId, String name, List<String> path) {}
    public record Person(UUID id, String fullName) {}

    public record Detail(UUID id, String code, long version, Type type, Severity severity, Status status,
                         String title, String workaround, List<Area> areas, Person owner, boolean needsReassignment,
                         Instant detectedAt, Instant createdAt, Instant nextUpdateDueAt, boolean updateOverdue,
                         Instant estimatedRestoreAt, Instant restoredAt, Instant cancelledAt, long linkedTicketCount,
                         int lastRecipientCount, List<Action> allowedActions, boolean replayed) {}

    public record Summary(UUID id, String code, Type type, Severity severity, Status status, String title,
                          List<Area> areas, Person owner, Instant nextUpdateDueAt, boolean updateOverdue,
                          Instant estimatedRestoreAt, long linkedTicketCount, Instant createdAt) {}

    public record Update(UUID id, long sequence, Kind kind, Visibility visibility, String message, Status fromStatus,
                         Status toStatus, Instant nextUpdateDueAt, Instant estimatedRestoreAt, String workaround,
                         List<Area> areas, Person actor, Instant occurredAt, int recipientCount) {}
}
