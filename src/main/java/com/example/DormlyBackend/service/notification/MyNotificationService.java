package com.example.DormlyBackend.service.notification;

import com.example.DormlyBackend.dto.response.InboxNotificationResponseDto;
import com.example.DormlyBackend.entity.notification.NotificationLog;
import com.example.DormlyBackend.enums.InboxNotificationType;
import com.example.DormlyBackend.repository.NotificationLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneId;
import java.util.UUID;

/**
 * The inbox of one account, read from the staff send log.
 *
 * <p>A notice belongs to the account its recipient pointed at when it was queued. Delivery status is
 * ignored: a notice that could not be e-mailed or pushed was still addressed to the person, and the
 * inbox is how they read it. Technical delivery data never leaves this service.
 */
@Service
@RequiredArgsConstructor
public class MyNotificationService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt", "id");

    private final NotificationLogRepository logRepository;

    /**
     * @param userId id of the signed-in user, taken from the session
     * @param page   0-based, clamped to at least 0
     * @param size   clamped to 1..100
     * @return that user's notices, newest first
     */
    @Transactional(readOnly = true)
    public Page<InboxNotificationResponseDto> list(UUID userId, int page, int size) {
        PageRequest pageRequest = PageRequest.of(
                Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE), NEWEST_FIRST);
        return logRepository.findInbox(userId, pageRequest).map(this::toDto);
    }

    private InboxNotificationResponseDto toDto(NotificationLog notice) {
        return new InboxNotificationResponseDto(
                notice.getEventId(),
                InboxNotificationType.GENERAL,
                notice.getSubject(),
                notice.getMessage(),
                // The log stores server-local date-times.
                notice.getCreatedAt().atZone(ZoneId.systemDefault()).toInstant());
    }
}
