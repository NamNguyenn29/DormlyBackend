package com.example.DormlyBackend.incident;

import com.example.DormlyBackend.configuration.security.UserPrincipal;
import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;
import com.example.DormlyBackend.exception.code.ErrorCode;
import com.example.DormlyBackend.exception.factory.ExceptionFactory;

@Component("incidentAccessPolicy")
@RequiredArgsConstructor
public class IncidentAccessPolicy {
    static final String OPERATORS = "hasAnyRole('ADMIN','STAFF') and @incidentAccessPolicy.active(principal)";
    static final String REPORTERS = "hasAnyRole('ADMIN','STAFF','MANAGER') and @incidentAccessPolicy.active(principal)";
    static final String SELF = "hasAnyRole('ADMIN','STAFF','USER') and @incidentAccessPolicy.active(principal)";

    private final UserRepository users;

    public boolean active(Object principal) {
        return principal instanceof UserPrincipal user && users.findById(user.getId()).filter(User::isActive).isPresent();
    }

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
