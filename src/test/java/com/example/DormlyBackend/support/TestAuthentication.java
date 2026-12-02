package com.example.DormlyBackend.support;

import com.example.DormlyBackend.configuration.security.UserPrincipal;
import com.example.DormlyBackend.entity.authentication.User;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;

/** Signs a MockMvc request in as a persisted account, with the authorities a real token would carry. */
public final class TestAuthentication {

    private TestAuthentication() {
    }

    /**
     * @param user persisted account whose roles are already loaded
     * @return a post processor that makes the request run as {@code user}
     */
    public static RequestPostProcessor asUser(User user) {
        Set<SimpleGrantedAuthority> authorities = user.getRoles().stream()
                .map(role -> new SimpleGrantedAuthority("ROLE_" + role.getName().toUpperCase(Locale.ROOT)))
                .collect(Collectors.toSet());
        UserPrincipal principal = new UserPrincipal(user.getId(), user.getEmail(), user.getFullName(), authorities);
        return authentication(new UsernamePasswordAuthenticationToken(principal, null, authorities));
    }
}
