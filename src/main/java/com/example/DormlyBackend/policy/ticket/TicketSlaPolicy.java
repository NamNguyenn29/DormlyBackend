package com.example.DormlyBackend.policy.ticket;

import com.example.DormlyBackend.enums.TicketPriority;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;

/**
 * Response and resolution allowances per ticket priority, read from a versioned JSON document.
 * <p>
 * The document shipped on the classpath ({@value #SHIPPED_RESOURCE}) is the single source of the
 * values. Its version is stored with each deadline it produces, so deadlines already on tickets are
 * not recomputed when the file changes.
 */
public final class TicketSlaPolicy {

    public static final String SHIPPED_RESOURCE = "/ticket-sla-policy-v1.json";

    private final Map<TicketPriority, SlaPolicySnapshot> rules;

    private TicketSlaPolicy(Map<TicketPriority, SlaPolicySnapshot> rules) {
        this.rules = rules;
    }

    /**
     * Reads a policy document: a {@code version} and, for every {@link TicketPriority}, positive
     * {@code responseHours} and {@code resolutionHours} under {@code rules}.
     *
     * @param json the document; not closed by this method
     * @return the parsed policy
     * @throws IllegalStateException if the document cannot be read or any value is missing or not positive
     */
    public static TicketSlaPolicy read(InputStream json) {
        JsonNode document;
        try {
            document = new ObjectMapper().readTree(json);
        } catch (IOException e) {
            throw new IllegalStateException("Ticket SLA policy cannot be read", e);
        }
        String version = document.path("version").asText("");
        if (version.isBlank()) {
            throw new IllegalStateException("Ticket SLA policy has no version");
        }
        Map<TicketPriority, SlaPolicySnapshot> rules = new EnumMap<>(TicketPriority.class);
        for (TicketPriority priority : TicketPriority.values()) {
            JsonNode rule = document.path("rules").path(priority.name());
            rules.put(priority, new SlaPolicySnapshot(version, priority,
                    hours(rule, priority, "responseHours"), hours(rule, priority, "resolutionHours")));
        }
        return new TicketSlaPolicy(rules);
    }

    private static Duration hours(JsonNode rule, TicketPriority priority, String field) {
        int value = rule.path(field).asInt(0);
        if (value <= 0) {
            throw new IllegalStateException("Ticket SLA policy needs a positive " + field + " for " + priority);
        }
        return Duration.ofHours(value);
    }

    /**
     * @param priority ticket priority; {@code null} is treated as {@code MEDIUM}
     * @return this policy's allowances for the priority
     */
    public SlaPolicySnapshot ruleFor(TicketPriority priority) {
        return rules.get(priority == null ? TicketPriority.MEDIUM : priority);
    }

    /**
     * Allowances from the shipped policy file, which is read once on first use.
     *
     * @param priority ticket priority; {@code null} is treated as {@code MEDIUM}
     * @return the shipped allowances for the priority
     */
    public static SlaPolicySnapshot snapshot(TicketPriority priority) {
        return ShippedTicketSlaPolicy.INSTANCE.ruleFor(priority);
    }
}
