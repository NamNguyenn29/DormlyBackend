package com.example.DormlyBackend.policy;

import com.example.DormlyBackend.configuration.security.UserPrincipal;
import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ActiveAccountPolicy {
    public static final String REPORTERS = "hasAnyRole('ADMIN','STAFF','MANAGER') and @activeAccountPolicy.active(principal)";
    public static final String OPERATORS = "hasAnyRole('ADMIN','STAFF') and @activeAccountPolicy.active(principal)";

    private final UserRepository users;

    public boolean active(Object principal) {
        return principal instanceof UserPrincipal user && users.findById(user.getId()).filter(User::isActive).isPresent();
    }
}
