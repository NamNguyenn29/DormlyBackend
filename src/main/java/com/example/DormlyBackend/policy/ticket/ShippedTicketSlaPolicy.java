package com.example.DormlyBackend.policy.ticket;

import java.io.IOException;
import java.io.InputStream;

/** Holds the classpath policy so it is loaded once, and only when first asked for. */
final class ShippedTicketSlaPolicy {

    static final TicketSlaPolicy INSTANCE = load();

    private ShippedTicketSlaPolicy() {
    }

    private static TicketSlaPolicy load() {
        try (InputStream file = ShippedTicketSlaPolicy.class.getResourceAsStream(TicketSlaPolicy.SHIPPED_RESOURCE)) {
            if (file == null) {
                throw new IllegalStateException("Missing " + TicketSlaPolicy.SHIPPED_RESOURCE);
            }
            return TicketSlaPolicy.read(file);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot close " + TicketSlaPolicy.SHIPPED_RESOURCE, e);
        }
    }
}
