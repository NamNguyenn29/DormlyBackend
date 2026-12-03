package com.example.DormlyBackend.service.notification;

import com.example.DormlyBackend.entity.notification.NotificationLog;
import com.example.DormlyBackend.enums.ChannelType;
import com.example.DormlyBackend.repository.NotificationLogRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;

@SpringBootTest
@ActiveProfiles("test")
class RetryFailedSchedulerIntegrationTest {

    @Autowired
    private RetryFailedScheduler scheduler;

    @Autowired
    private NotificationLogRepository logRepository;

    @MockBean
    private NotificationProducer producer;

    @Test
    @DisplayName("A recently failed notification is sent again and the attempt is counted")
    void recentFailureIsResentAndCounted() {
        String recipient = "retry-" + UUID.randomUUID() + "@test.com";
        NotificationLog failed = logRepository.save(NotificationLog.builder()
                .eventId(UUID.randomUUID().toString())
                .recipient(recipient)
                .channel(ChannelType.EMAIL)
                .subject("Retry me")
                .message("Body")
                .status("FAILED")
                .sourceService("test")
                .retryCount(1)
                .createdAt(LocalDateTime.now().minusMinutes(10))
                .build());

        scheduler.retryFailed();

        verify(producer).send(argThat(e -> recipient.equals(e.getRecipient())));
        assertEquals(2, logRepository.findById(failed.getId()).orElseThrow().getRetryCount());
    }
}
