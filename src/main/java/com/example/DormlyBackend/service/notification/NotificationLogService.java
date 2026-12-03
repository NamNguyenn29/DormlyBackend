package com.example.DormlyBackend.service.notification;


import com.example.DormlyBackend.dto.notification.NotificationEvent;
import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.entity.notification.NotificationLog;
import com.example.DormlyBackend.repository.NotificationLogRepository;
import com.example.DormlyBackend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationLogService {

    private final NotificationLogRepository logRepo;
    private final UserRepository userRepository;

    /**
     * Records a notice before it is handed to Kafka, linking it to the recipient's account so that
     * the account's inbox can show it. A repeated event id is ignored.
     *
     * @param event      the notice, one recipient and one channel
     * @param dispatchId shared by the events that carry the same notice to the same recipient over
     *                   several channels, so the inbox lists it once; null for a single channel
     */
    @Transactional
    public void saveQueued(NotificationEvent event, String dispatchId) {
        // Idempotent: bỏ qua nếu eventId đã tồn tại (retry từ client)
        if (logRepo.findByEventId(event.getEventId()).isPresent()) {
            log.warn("[LOG] Duplicate eventId={}, skip saveQueued", event.getEventId());
            return;
        }
        NotificationLog log = NotificationLog.builder()
                .eventId(event.getEventId())
                .recipient(event.getRecipient())
                .recipientUserId(userRepository.findByRecipientAddress(event.getRecipient())
                        .map(User::getId)
                        .orElse(null))
                .dispatchId(dispatchId)
                .channel(event.getChannel())
                .subject(event.getSubject())
                .message(event.getMessage())
                .status("QUEUED")
                .sourceService(event.getSourceService() != null ? event.getSourceService() : "api")
                .retryCount(0)
                .createdAt(event.getCreatedAt())
                .build();
        logRepo.save(log);
    }

    /**
     * Gọi từ mỗi consumer sau khi xử lý thành công.
     */
    @Transactional
    public void markSuccess(String eventId) {
        logRepo.updateStatus(eventId, "SUCCESS", null);
    }

    /**
     * Gọi từ mỗi consumer khi xử lý thất bại (trước khi Kafka retry).
     */
    @Transactional
    public void markFailed(String eventId, String errorMessage) {
        logRepo.findByEventId(eventId).ifPresent(log -> {
            logRepo.incrementRetryCount(log.getId());
            logRepo.updateStatus(eventId, "FAILED", errorMessage);
        });
    }

    /**
     * Gọi từ DltConsumer — hết retry.
     */
    @Transactional
    public void markDead(String eventId, String errorMessage) {
        logRepo.updateStatus(eventId, "DEAD", errorMessage);
    }
}