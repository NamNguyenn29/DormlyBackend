package com.example.DormlyBackend.configuration;

import com.example.DormlyBackend.enums.TicketPhase3Mode;
import com.example.DormlyBackend.repository.TicketPhase3ActivationRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TicketPhase3ConfigurationTest {

    private TicketPhase3Mode modeFor(String configured) {
        TicketPhase3Configuration configuration = new TicketPhase3Configuration();
        ReflectionTestUtils.setField(configuration, "configuredMode", configured);
        return configuration.ticketPhase3Mode(Mockito.mock(TicketPhase3ActivationRepository.class));
    }

    @Test
    @DisplayName("A blank mode, as an empty environment variable gives, means ACTIVE")
    void blankModeIsActive() {
        assertEquals(TicketPhase3Mode.ACTIVE, modeFor(""));
    }

    @Test
    @DisplayName("A misspelt mode stops startup")
    void unknownModeIsRejected() {
        assertThrows(IllegalStateException.class, () -> modeFor("ACTVE"));
    }
}
