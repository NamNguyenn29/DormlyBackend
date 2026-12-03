package com.example.DormlyBackend.dto.response;

import com.example.DormlyBackend.enums.TicketCloseReason;
import com.example.DormlyBackend.enums.TicketPriority;
import com.example.DormlyBackend.enums.TicketReopenStatus;
import com.example.DormlyBackend.enums.TicketStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TicketMetricRecordDto {
    private UUID ticketId;
    private String ticketCode;
    private UUID cycleId;
    private UUID closureId;
    private Instant createdAt;
    private Instant openedAt;
    private Instant respondedAt;
    private Instant resolvedAt;
    private Instant closedAt;
    private Instant baselineDueAt;
    private Instant endedAt;
    private Double calculatedValue;
    private boolean included;
    private String exclusionReason;
    private boolean breached;
    private Long obligationCount;
    private Long breachedObligationCount;
    private TicketCloseReason closeReason;
    private String closeNote;
    private UUID reopenRequestId;
    private TicketReopenStatus reopenStatus;
    private TicketStatus status;
    private TicketPriority priority;
    private UUID buildingNodeId;
    private List<UUID> assigneeIds;
    private String ageBucket;
}
