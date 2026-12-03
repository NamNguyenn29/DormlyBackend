package com.example.DormlyBackend.incident;

import com.example.DormlyBackend.policy.ActiveAccountPolicy;

import java.util.UUID;
import com.example.DormlyBackend.exception.code.ErrorCode;
import com.example.DormlyBackend.exception.factory.ExceptionFactory;

public class IncidentAccessPolicy {
    static final String OPERATORS = ActiveAccountPolicy.OPERATORS;
    static final String REPORTERS = ActiveAccountPolicy.REPORTERS;
    static final String SELF = "hasAnyRole('ADMIN','STAFF','USER') and @activeAccountPolicy.active(principal)";

    static boolean canSeeLinkedIncident(boolean operator, UUID viewer, UUID reporter) {
        return operator || reporter.equals(viewer);
    }

    static String relatedSql(String resident) {
        return "(" + resident + " OR " + IncidentAudience.LINKED_REPORTER + " OR " + IncidentAudience.PRIOR_RECIPIENT + ")";
    }

    static void requireRelated(boolean related) {
        if (!related) {
            throw ExceptionFactory.business(ErrorCode.INCIDENT_FORBIDDEN);
        }
    }
}
