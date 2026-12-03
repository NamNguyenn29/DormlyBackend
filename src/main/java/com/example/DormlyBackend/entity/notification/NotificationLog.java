package com.example.DormlyBackend.entity.notification;


import com.example.DormlyBackend.enums.ChannelType;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(indexes = @Index(name = "idx_notification_log_recipient_user", columnList = "recipient_user_id, created_at"))
public class NotificationLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true, nullable = false, length = 64)
    private String eventId;

    @Column(nullable = false)
    private String recipient;

    /**
     * Account the recipient pointed at when the notice was queued, or null when it matched none.
     * Ownership of a notice is decided by this id, never by the address, which can change later.
     */
    @JsonIgnore
    @Column(name = "recipient_user_id")
    private UUID recipientUserId;

    /** Shared by the per-channel rows of one notice to one recipient; null for a single-channel send. */
    @JsonIgnore
    @Column(name = "dispatch_id", length = 64)
    private String dispatchId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ChannelType channel;

    private String subject;

    @Column(columnDefinition = "NVARCHAR(MAX)")
    private String message;

    @Column(nullable = false, length = 20)
    private String status;           // QUEUED | SUCCESS | FAILED | DEAD

    @Column(columnDefinition = "TEXT")
    private String errorMessage;

    @Column(nullable = false, length = 50)
    private String sourceService;    // api | scheduler | order-service | ...

    private int retryCount;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    private LocalDateTime processedAt;
}