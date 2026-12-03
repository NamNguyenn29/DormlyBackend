package com.example.DormlyBackend.service.notification;

import com.example.DormlyBackend.dto.response.InboxNotificationResponseDto;
import com.example.DormlyBackend.enums.InboxNotificationType;
import com.example.DormlyBackend.incident.IncidentNotices;
import com.example.DormlyBackend.incident.NotificationInboxQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class MyNotificationService {
    private final NotificationInboxQuery inbox;
    private final IncidentNotices incidents;

    @Transactional(readOnly = true)
    public Page<InboxNotificationResponseDto> list(UUID userId, boolean unreadOnly, int page, int size) {
        PageRequest pagination = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100));
        return inbox.list(userId, unreadOnly, pagination).map(item -> item.incident()
                ? new InboxNotificationResponseDto.Incident(item.id(), InboxNotificationType.INCIDENT,
                    item.title(), item.message(), item.createdAt(), item.incidentId(), item.incidentCode(),
                    item.status(), item.kind(), item.readAt())
                : new InboxNotificationResponseDto.General(item.id(), InboxNotificationType.GENERAL,
                    item.title(), item.message(), item.createdAt()));
    }

    public long unreadCount(UUID userId) {
        return incidents.unreadCount(userId);
    }

    public InboxNotificationResponseDto markRead(UUID userId, String id) {
        var item = incidents.markRead(userId, id);
        return new InboxNotificationResponseDto.Incident(item.id(), InboxNotificationType.INCIDENT, item.title(), item.message(),
                item.createdAt(), item.incidentId(), item.incidentCode(), item.status(), item.kind(), item.readAt());
    }
}
