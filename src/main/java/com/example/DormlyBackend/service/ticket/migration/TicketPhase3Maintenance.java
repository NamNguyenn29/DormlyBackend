package com.example.DormlyBackend.service.ticket.migration;

import com.example.DormlyBackend.enums.TicketPhase3Mode;
import com.example.DormlyBackend.service.ticket.TicketPhase3ActivationRunner;
import com.example.DormlyBackend.service.ticket.TicketPhase3MigrationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.UUID;

/**
 * The operator's actions for tickets created before the current ticket flow. Conversion adds the
 * data those tickets lack and never deletes a ticket, comment or history entry.
 * <p>
 * {@code preflight} only reads. {@code convert} requires the running process to be in
 * {@code READ_ONLY} mode, so that neither requests nor scheduled jobs write tickets while the
 * conversion runs; running it again converts only what is still unconverted.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class TicketPhase3Maintenance {

    private static final String PREFLIGHT = "preflight";
    private static final String CONVERT = "convert";
    private static final int BATCH_SIZE = 50;
    private static final int SUCCEEDED = 0;
    private static final int FAILED = 1;
    private static final int REFUSED = 2;

    private final TicketPhase3MigrationService migrationService;
    private final TicketPhase3ActivationRunner activationRunner;
    private final TicketPhase3Mode phase3Mode;
    private final Clock clock;

    /**
     * Runs one maintenance action and logs its report.
     *
     * @param action {@code preflight} or {@code convert}
     * @return process exit code: 0 on success, 1 when tickets block the conversion or it fails,
     *         2 when the action is unknown or not allowed in the current mode
     */
    public int execute(String action) {
        if (PREFLIGHT.equals(action)) {
            return preflight();
        }
        if (CONVERT.equals(action)) {
            return convert();
        }
        log.error("[TICKET-MAINTENANCE] Unknown action '{}'; use {} or {}", action, PREFLIGHT, CONVERT);
        return REFUSED;
    }

    private int preflight() {
        MigrationPreflight report = migrationService.preflight();
        log.info("[TICKET-MAINTENANCE] {} unconverted ticket(s), {} ready, {} blocking",
                report.getTotalLegacyTickets(), report.getEligibleTickets(), report.getBlockerTicketIds().size());
        report.getWarnings().forEach(warning -> log.warn("[TICKET-MAINTENANCE] {}", warning));
        report.getAssigneeErrors().values().forEach(error -> log.error("[TICKET-MAINTENANCE] Blocker: {}", error));
        return report.hasBlockers() ? FAILED : SUCCEEDED;
    }

    private int convert() {
        if (phase3Mode != TicketPhase3Mode.READ_ONLY) {
            log.error("[TICKET-MAINTENANCE] convert needs TICKET_PHASE3_MODE=READ_ONLY, current mode is {}", phase3Mode);
            return REFUSED;
        }
        if (preflight() != SUCCEEDED) {
            log.error("[TICKET-MAINTENANCE] Nothing was converted; give each blocking ticket a staff assignee first");
            return FAILED;
        }
        try {
            MigrationReport report = activationRunner.runActivation(UUID.randomUUID(), clock.instant(), BATCH_SIZE);
            log.info("[TICKET-MAINTENANCE] Converted {} ticket(s)", report.getProcessedCount());
            return SUCCEEDED;
        } catch (RuntimeException e) {
            log.error("[TICKET-MAINTENANCE] Conversion stopped; run it again once the cause is fixed", e);
            return FAILED;
        }
    }
}
