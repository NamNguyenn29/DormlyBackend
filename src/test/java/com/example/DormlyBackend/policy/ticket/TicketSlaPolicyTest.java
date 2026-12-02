package com.example.DormlyBackend.policy.ticket;

import com.example.DormlyBackend.enums.TicketPriority;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TicketSlaPolicyTest {

    private static final String EDITED = """
            {"version": "v9", "rules": {
              "LOW": {"responseHours": 2, "resolutionHours": 3},
              "MEDIUM": {"responseHours": 4, "resolutionHours": 5},
              "HIGH": {"responseHours": 6, "resolutionHours": 7},
              "URGENT": {"responseHours": 8, "resolutionHours": 9}}}
            """;

    private static InputStream json(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("Deadlines and version come from the policy document")
    void readsRulesFromDocument() {
        SlaPolicySnapshot high = TicketSlaPolicy.read(json(EDITED)).ruleFor(TicketPriority.HIGH);

        assertEquals("v9", high.version());
        assertEquals(Duration.ofHours(6), high.response());
        assertEquals(Duration.ofHours(7), high.resolution());
    }

    @Test
    @DisplayName("Tickets use the shipped policy file")
    void snapshotUsesShippedFile() throws IOException {
        try (InputStream file = getClass().getResourceAsStream("/ticket-sla-policy-v1.json")) {
            TicketSlaPolicy shipped = TicketSlaPolicy.read(file);
            for (TicketPriority priority : TicketPriority.values()) {
                assertEquals(shipped.ruleFor(priority), TicketSlaPolicy.snapshot(priority));
            }
        }
        assertEquals(TicketSlaPolicy.snapshot(TicketPriority.MEDIUM), TicketSlaPolicy.snapshot(null));
    }

    /** Each case damages one thing while keeping the document valid JSON. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "\"URGENT\"             | \"OTHER\"",
            "\"responseHours\": 6   | \"responseHours\": 0",
            "\"responseHours\": 6,  | ''",
            "\"version\": \"v9\", | ''"})
    @DisplayName("An incomplete policy document is rejected")
    void rejectsIncompleteDocument(String original, String replacement) {
        String broken = EDITED.replace(original, replacement);

        assertThrows(IllegalStateException.class, () -> TicketSlaPolicy.read(json(broken)));
    }
}
