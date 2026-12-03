package com.example.DormlyBackend.incident;

import com.example.DormlyBackend.exception.code.ErrorCode;
import com.example.DormlyBackend.exception.factory.ExceptionFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static com.example.DormlyBackend.incident.IncidentApi.*;

final class IncidentLifecycle {
    private static final Duration REOPEN_WINDOW = Duration.ofHours(24);

    private IncidentLifecycle() {}

    static void requireOpen(Incident incident) {
        if (!incident.status().isOpen()) {
            throw ExceptionFactory.business(ErrorCode.INCIDENT_STATE_CONFLICT, "Incident must be open for this action");
        }
    }

    static Kind transition(Incident incident, Status target, Instant now) {
        if (incident.status().isOpen() && target == Status.RESTORED) {
            return Kind.RESTORED;
        }
        if (incident.status().isOpen() && target == Status.CANCELLED) {
            return Kind.CANCELLED;
        }
        if (target == Status.IN_PROGRESS) {
            if (incident.status() == Status.INVESTIGATING) {
                return Kind.STATUS_CHANGED;
            }
            if (canReopen(incident, now)) {
                return Kind.REOPENED;
            }
        }
        throw ExceptionFactory.business(ErrorCode.INCIDENT_STATE_CONFLICT,
                "Cannot move an incident from " + incident.status() + " to " + target);
    }

    static List<Action> allowedActions(Incident incident, Instant now) {
        var actions = new ArrayList<>(List.of(Action.ADD_INTERNAL_NOTE));
        if (incident.status().isOpen()) {
            actions.addAll(List.of(Action.POST_UPDATE, Action.RESTORE, Action.CANCEL, Action.CHANGE_AREAS, Action.EDIT_DETAILS));
        }
        if (incident.status() == Status.INVESTIGATING) {
            actions.add(Action.START_PROGRESS);
        }
        if (canReopen(incident, now)) {
            actions.add(Action.REOPEN);
        }
        if (incident.status() != Status.CANCELLED) {
            actions.add(Action.LINK_TICKETS);
        }
        return actions;
    }

    private static boolean canReopen(Incident incident, Instant now) {
        return incident.status() == Status.RESTORED && !now.isAfter(incident.restoredAt().plus(REOPEN_WINDOW));
    }
}
