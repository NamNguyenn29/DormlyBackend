package com.example.DormlyBackend.service.ticket.migration;

import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.entity.ticket.Ticket;
import com.example.DormlyBackend.enums.TicketCategory;
import com.example.DormlyBackend.enums.TicketPhase3Mode;
import com.example.DormlyBackend.enums.TicketPriority;
import com.example.DormlyBackend.enums.TicketStatus;
import com.example.DormlyBackend.repository.TicketRepository;
import com.example.DormlyBackend.repository.UserRepository;
import com.example.DormlyBackend.service.ticket.TicketPhase3ActivationRunner;
import com.example.DormlyBackend.service.ticket.TicketPhase3MigrationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.ActiveProfiles;

import java.time.Clock;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class TicketPhase3MaintenanceIntegrationTest {

    @Autowired
    private TicketPhase3MigrationService migrationService;

    @Autowired
    private TicketPhase3ActivationRunner activationRunner;

    @Autowired
    private TicketPendingConversionReporter pendingReporter;

    @Autowired
    private TicketRepository ticketRepository;

    @Autowired
    private UserRepository userRepository;

    private Ticket created;

    @AfterEach
    void removeTicket() {
        // A leftover blocking ticket would stop every other conversion test
        if (created != null) {
            Ticket current = ticketRepository.findById(created.getId()).orElseThrow();
            if (current.getPhase3EnabledAt() == null) {
                ticketRepository.delete(current);
            }
        }
    }

    private TicketPhase3Maintenance maintenance(TicketPhase3Mode mode) {
        return new TicketPhase3Maintenance(migrationService, activationRunner, mode, Clock.systemUTC());
    }

    private Ticket unconverted(TicketStatus status) {
        User reporter = new User();
        reporter.setEmail("maintenance-" + UUID.randomUUID() + "@test.com");
        reporter.setFullName("Maintenance Reporter");
        reporter.setPassword("pass");
        reporter.setActive(true);
        reporter = userRepository.save(reporter);

        Ticket ticket = new Ticket();
        ticket.setCode("M-" + (System.nanoTime() % 10000000000L));
        ticket.setTitle("Ticket from the old flow");
        ticket.setDescription("Old ticket");
        ticket.setCategory(TicketCategory.FACILITY);
        ticket.setPriority(TicketPriority.MEDIUM);
        ticket.setStatus(status);
        ticket.setReporter(reporter);
        created = ticketRepository.save(ticket);
        return created;
    }

    private Ticket reload(Ticket ticket) {
        return ticketRepository.findById(ticket.getId()).orElseThrow();
    }

    @Test
    @DisplayName("convert in READ_ONLY converts the old tickets and succeeds")
    void convertInReadOnly() {
        Ticket ticket = unconverted(TicketStatus.OPEN);

        assertEquals(0, maintenance(TicketPhase3Mode.READ_ONLY).execute("convert"));

        assertNotNull(reload(ticket).getPhase3EnabledAt());
    }

    @Test
    @DisplayName("convert is refused while the process could still write tickets")
    void convertNeedsReadOnly() {
        Ticket ticket = unconverted(TicketStatus.OPEN);

        assertEquals(2, maintenance(TicketPhase3Mode.ACTIVE).execute("convert"));

        assertNull(reload(ticket).getPhase3EnabledAt());
    }

    @Test
    @DisplayName("preflight names a blocking ticket, fails, and changes nothing")
    void preflightReportsBlockers(CapturedOutput output) {
        Ticket ticket = unconverted(TicketStatus.IN_PROGRESS);

        assertEquals(1, maintenance(TicketPhase3Mode.ACTIVE).execute("preflight"));
        assertEquals(1, maintenance(TicketPhase3Mode.READ_ONLY).execute("convert"));

        assertNull(reload(ticket).getPhase3EnabledAt());
        assertTrue(output.getAll().contains(ticket.getCode()));
    }

    @Test
    @DisplayName("an unknown action is rejected")
    void unknownAction() {
        assertEquals(2, maintenance(TicketPhase3Mode.READ_ONLY).execute("migrate-everything"));
    }

    @Test
    @DisplayName("startup warns while old tickets await conversion")
    void warnsAboutUnconvertedTickets(CapturedOutput output) {
        unconverted(TicketStatus.OPEN);

        pendingReporter.report();

        assertTrue(output.getAll().contains("await conversion"));
    }
}
