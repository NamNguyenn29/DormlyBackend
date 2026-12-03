package com.example.DormlyBackend.configuration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Checks the registered jobs without running them against the shared database.
 */
@SpringBootTest(properties = "app.scheduling.enabled=true")
@ActiveProfiles("test")
@DirtiesContext
class ScheduledJobsRegistrationTest {

    @Autowired
    private ObjectProvider<ScheduledTaskHolder> taskHolders;

    @MockBean
    private TaskScheduler taskScheduler;

    @Test
    @DisplayName("The application schedules the ticket jobs and the failed notification retry")
    void scheduledJobsAreRegistered() {
        Set<String> jobs = taskHolders.stream()
                .flatMap(holder -> holder.getScheduledTasks().stream())
                .map(task -> shortName(task.getTask().getRunnable().toString()))
                .collect(Collectors.toSet());

        assertEquals(Set.of(
                "TicketOverdueScheduler.alertOverdue",
                "TicketConfirmationScheduler.runScheduled",
                "TicketDigestScheduler.runScheduled",
                "TicketOutboxDispatcher.dispatchScheduled",
                "RetryFailedScheduler.retryFailed"), jobs);
    }

    /** Drops the package from a {@code package.Class.method} job name. */
    private static String shortName(String qualified) {
        String[] parts = qualified.split("\\.");
        return parts[parts.length - 2] + "." + parts[parts.length - 1];
    }
}
