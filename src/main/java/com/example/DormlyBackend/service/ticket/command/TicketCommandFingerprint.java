package com.example.DormlyBackend.service.ticket.command;

import com.example.DormlyBackend.policy.ticket.TicketOperation;

import com.example.DormlyBackend.util.CommandFingerprint;

public final class TicketCommandFingerprint {

    private TicketCommandFingerprint() {}

    public static String hash(TicketOperation operation, String canonicalPayload, long expectedVersion, String evidenceFingerprint) {
        String raw = (operation != null ? operation.name() : "") + "|"
                + expectedVersion + "|"
                + (canonicalPayload != null ? canonicalPayload : "") + "|"
                + (evidenceFingerprint != null ? evidenceFingerprint : "");
        return CommandFingerprint.sha256(raw);
    }
}
