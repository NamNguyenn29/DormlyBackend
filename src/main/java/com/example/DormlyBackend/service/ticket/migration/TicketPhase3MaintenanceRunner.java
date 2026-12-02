package com.example.DormlyBackend.service.ticket.migration;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Component;

/**
 * Command line entry point: starting the application with
 * {@code --ticket.phase3.maintenance=preflight|convert} runs that action and then exits the process
 * with the code of {@link TicketPhase3Maintenance#execute}. Without the property nothing happens.
 */
@Component
@ConditionalOnProperty("ticket.phase3.maintenance")
@RequiredArgsConstructor
public class TicketPhase3MaintenanceRunner implements ApplicationRunner {

    private final TicketPhase3Maintenance maintenance;
    private final ConfigurableApplicationContext context;

    @Value("${ticket.phase3.maintenance}")
    private String action;

    @Override
    public void run(ApplicationArguments args) {
        int exitCode = maintenance.execute(action);
        System.exit(SpringApplication.exit(context, () -> exitCode));
    }
}
