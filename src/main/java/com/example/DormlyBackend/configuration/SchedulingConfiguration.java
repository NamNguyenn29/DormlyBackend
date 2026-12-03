package com.example.DormlyBackend.configuration;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Turns on the application's {@code @Scheduled} jobs: ticket overdue checks, confirmation reminders
 * and automatic closing, the daily overdue digest, delivery of queued ticket notifications and the
 * retry of failed general notifications. Without this class none of them ever runs.
 *
 * <p>Jobs are on by default. {@code app.scheduling.enabled=false} turns all of them off (the test
 * profile does, so that background work cannot change data under a test). A one-off ticket
 * maintenance process ({@code ticket.phase3.maintenance}) never runs them.
 *
 * <p>Every running application instance schedules these jobs.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.scheduling.enabled", havingValue = "true", matchIfMissing = true)
@ConditionalOnExpression("'${ticket.phase3.maintenance:}'.isEmpty()")
public class SchedulingConfiguration {
}
