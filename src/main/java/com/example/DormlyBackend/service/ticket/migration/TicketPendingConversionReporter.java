package com.example.DormlyBackend.service.ticket.migration;

import com.example.DormlyBackend.enums.TicketPhase3Mode;
import com.example.DormlyBackend.repository.TicketRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Tells the operator at startup that tickets from before the current flow still need converting:
 * until then they cannot be resolved or closed and are not checked for overdue deadlines.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class TicketPendingConversionReporter {

    private final TicketRepository ticketRepository;
    private final TicketPhase3Mode phase3Mode;

    /** Logs a warning with the number of unconverted tickets; silent when there are none or in {@code LEGACY} mode. */
    @EventListener(ApplicationReadyEvent.class)
    public void report() {
        if (phase3Mode == TicketPhase3Mode.LEGACY) {
            return;
        }
        long pending = ticketRepository.countByPhase3EnabledAtIsNull();
        if (pending > 0) {
            log.warn("[TICKET-MAINTENANCE] {} ticket(s) await conversion; see docs/runbooks/ticket-phase3-cutover.md",
                    pending);
        }
    }
}
