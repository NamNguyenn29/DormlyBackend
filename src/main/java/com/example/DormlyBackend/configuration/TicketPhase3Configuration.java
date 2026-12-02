package com.example.DormlyBackend.configuration;

import com.example.DormlyBackend.enums.TicketPhase3Mode;
import com.example.DormlyBackend.repository.TicketPhase3ActivationRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.util.Arrays;
import java.util.Locale;

@Configuration
public class TicketPhase3Configuration {

    @Value("${ticket.phase3.mode:ACTIVE}")
    private String configuredMode;

    @Bean
    public Clock ticketClock() {
        return Clock.systemUTC();
    }

    @Bean
    public TicketPhase3Mode ticketPhase3Mode(TicketPhase3ActivationRepository activationRepository) {
        TicketPhase3Mode mode = parseMode(configuredMode);

        if (mode == TicketPhase3Mode.LEGACY) {
            boolean alreadyActivated = activationRepository.findTopByOrderByCreatedAtDesc()
                    .map(a -> "COMPLETED".equalsIgnoreCase(a.getStatus()))
                    .orElse(false);
            if (alreadyActivated) {
                throw new IllegalStateException("Database has already been activated for Ticket Phase 3; LEGACY mode is forbidden");
            }
        }
        return mode;
    }

    /** Blank means {@code ACTIVE}; a misspelt mode stops startup instead of silently picking one. */
    private static TicketPhase3Mode parseMode(String value) {
        if (value == null || value.isBlank()) {
            return TicketPhase3Mode.ACTIVE;
        }
        try {
            return TicketPhase3Mode.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("Unknown ticket.phase3.mode '" + value + "'; expected one of "
                    + Arrays.toString(TicketPhase3Mode.values()), e);
        }
    }
}
