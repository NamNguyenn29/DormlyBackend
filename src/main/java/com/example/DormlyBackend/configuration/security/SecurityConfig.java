package com.example.DormlyBackend.configuration.security;

import java.util.List;

import com.example.DormlyBackend.configuration.security.oauth2.CustomOAuth2UserService;
import com.example.DormlyBackend.configuration.security.oauth2.OAuth2FailureHandler;
import com.example.DormlyBackend.configuration.security.oauth2.OAuth2SuccessHandler;
import com.example.DormlyBackend.configuration.security.oauth2.HttpCookieOAuth2AuthorizationRequestRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpMethod;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import lombok.RequiredArgsConstructor;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

        private final JwtAuthenticationFilter jwtAuthFilter;
        private final AuthenticationProvider authenticationProvider;
        private final AuthenticationEntryPoint jwtAuthEntryPoint;
        private final AccessDeniedHandler jwtAccessDeniedHandler;
        private final CustomOAuth2UserService customOAuth2UserService;
        private final OAuth2SuccessHandler successHandler;
        private final OAuth2FailureHandler failureHandler;
        private final HttpCookieOAuth2AuthorizationRequestRepository cookieAuthorizationRequestRepository;


        @Bean
        public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
                http
                                // Tắt CSRF (dùng JWT stateless)
                                .csrf(AbstractHttpConfigurer::disable)

                                // CORS
                                .cors(cors -> cors.configurationSource(corsConfigurationSource()))

                                // Headers bảo mật
                                .headers(headers -> headers
                                                .frameOptions(HeadersConfigurer.FrameOptionsConfig::deny)
                                                .contentTypeOptions(Customizer.withDefaults())
                                                .httpStrictTransportSecurity(hsts -> hsts
                                                                .includeSubDomains(true)
                                                                .maxAgeInSeconds(31536000))
                                                .xssProtection(Customizer.withDefaults()))

                                // Phân quyền
                                .authorizeHttpRequests(auth -> auth
                                                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                                                .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html", "/api-docs/**", "/actuator/health", "/ws", "/ws/**", "/login/oauth2/code/google/**").permitAll()
                                                .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login", "/api/v1/auth/refresh", "/api/v1/auth/logout", "/api/v1/auth/forgot-password", "/api/v1/auth/oauth2/token", "/api/v1/auth/firebase", "/api/request-code/register-code", "/api/request-code/forgot-password-code").permitAll()
                                                .requestMatchers(HttpMethod.GET, "/api/users/me/notifications/unread-count").hasRole("USER")
                                                .requestMatchers(HttpMethod.POST, "/api/users/me/notifications/*/read").hasRole("USER")
                                                .requestMatchers(HttpMethod.GET, "/api/incidents/metrics").hasAnyRole("ADMIN", "STAFF", "MANAGER")
                                                .requestMatchers(HttpMethod.GET, "/api/users/me/incidents", "/api/users/me/incidents/*").hasAnyRole("ADMIN", "STAFF", "USER")
                                                .requestMatchers("/api/incidents", "/api/incidents/**").hasAnyRole("ADMIN", "STAFF")
                                                .requestMatchers("/api/roles", "/api/roles/*", "/api/permissions", "/api/permissions/*", "/api/audit-logs").hasRole("ADMIN")
                                                .requestMatchers("/api/navigations/me").hasAnyRole("ADMIN", "STAFF", "USER", "MANAGER")
                                                .requestMatchers("/api/navigations", "/api/navigations/*").hasRole("ADMIN")
                                                .requestMatchers(HttpMethod.GET, "/api/residents").hasAnyRole("ADMIN", "STAFF")
                                                .requestMatchers(HttpMethod.GET, "/api/users/me/notifications", "/api/users/me/roommates").hasRole("USER")
                                                .requestMatchers(HttpMethod.GET, "/api/users/me/profile").hasRole("MANAGER")
                                                .requestMatchers(HttpMethod.PUT, "/api/users/me/profile", "/api/users/me/update-password").hasRole("MANAGER")
                                                .requestMatchers("/api/room-assignments", "/api/room-assignments/*", "/api/notifications", "/api/notifications/multi", "/api/notifications/logs", "/api/notifications/logs/*").hasAnyRole("ADMIN", "STAFF")
                                                .requestMatchers(HttpMethod.GET, "/api/users/profile/student-profiles", "/api/users/me/documents/grouped-by-user-id", "/api/invoices", "/api/tickets/metrics/records").hasAnyRole("ADMIN", "STAFF")
                                                .requestMatchers(HttpMethod.GET, "/api/users").hasRole("ADMIN")
                                                .requestMatchers(HttpMethod.POST, "/api/users").hasRole("ADMIN")
                                                .requestMatchers(HttpMethod.PATCH, "/api/users/toggle/*").hasRole("ADMIN")
                                                .requestMatchers(HttpMethod.DELETE, "/api/users/*").hasRole("ADMIN")
                                                .requestMatchers(HttpMethod.POST, "/api/building-nodes", "/api/node-types").hasRole("ADMIN")
                                                .requestMatchers(HttpMethod.PUT, "/api/building-nodes/*", "/api/node-types/*").hasRole("ADMIN")
                                                .requestMatchers(HttpMethod.DELETE, "/api/building-nodes/*", "/api/node-types/*").hasRole("ADMIN")
                                                .requestMatchers(HttpMethod.PATCH, "/api/users/me/documents/*/status", "/api/transfer-request/*/status").hasAnyRole("ADMIN", "STAFF")
                                                .requestMatchers(HttpMethod.DELETE, "/api/transfer-request/*").hasAnyRole("ADMIN", "STAFF")
                                                .requestMatchers(HttpMethod.POST, "/api/transfer-request/*/execute").hasAnyRole("ADMIN", "STAFF")
                                                .requestMatchers(HttpMethod.GET, "/api/users/*").hasAnyRole("ADMIN", "STAFF", "USER")
                                                .requestMatchers(HttpMethod.GET, "/api/invoices/*", "/api/users/me/invoices").hasAnyRole("ADMIN", "STAFF", "USER")
                                                .requestMatchers(HttpMethod.GET, "/api/users/me/tickets", "/api/users/me/tickets/*", "/api/users/me/tickets/*/history", "/api/users/me/tickets/*/reopen-requests", "/api/ticket-attachments/*").hasAnyRole("ADMIN", "STAFF", "USER")
                                                .requestMatchers(HttpMethod.POST, "/api/users/me/tickets", "/api/users/me/tickets/*/comments", "/api/users/me/tickets/*/confirm", "/api/users/me/tickets/*/request-rework", "/api/users/me/tickets/*/reopen-requests").hasAnyRole("ADMIN", "STAFF", "USER")
                                                .requestMatchers(HttpMethod.DELETE, "/api/ticket-attachments/*").hasAnyRole("ADMIN", "STAFF", "USER")
                                                .requestMatchers(HttpMethod.GET, "/api/building-nodes", "/api/building-nodes/*", "/api/building-nodes/tree/*", "/api/node-types", "/api/node-types/*", "/api/announcements", "/api/announcements/*", "/api/users/me/current-room", "/api/users/me/room-history", "/api/users/me/documents", "/api/users/me/documents/user/*", "/api/users/me/documents/grouped-by-user-id", "/api/users/profile/student-profile", "/api/users/profile/student-profiles", "/api/transfer-request", "/api/transfer-request/*").hasAnyRole("ADMIN", "STAFF", "USER")
                                                .requestMatchers(HttpMethod.POST, "/api/users/me/documents", "/api/transfer-request").hasAnyRole("ADMIN", "STAFF", "USER")
                                                .requestMatchers(HttpMethod.PUT, "/api/users/*", "/api/users/*/update-password", "/api/users/profile/student-profile").hasAnyRole("ADMIN", "STAFF", "USER")
                                                .requestMatchers(HttpMethod.GET, "/api/users/*", "/api/users/me/invoices", "/api/invoices/*", "/api/analytics/overview", "/api/analytics/residents", "/api/analytics/operations", "/api/tickets/metrics", "/api/tickets/metrics/records", "/api/tickets", "/api/tickets/board", "/api/tickets/*", "/api/tickets/*/history", "/api/tickets/*/reopen-requests", "/api/users/me/tickets", "/api/users/me/tickets/*", "/api/users/me/tickets/*/history", "/api/users/me/tickets/*/reopen-requests", "/api/ticket-attachments/*", "/uploads/user-documents/*", "/api/audit-logs", "/api/room-assignments", "/api/room-assignments/*", "/api/roles", "/api/roles/*", "/api/permissions", "/api/permissions/*", "/api/navigations", "/api/navigations/*", "/api/notifications/logs", "/api/notifications/logs/*", "/api/invoices").authenticated()
                                                .requestMatchers(HttpMethod.POST, "/api/users", "/api/building-nodes", "/api/node-types", "/api/announcements", "/api/audit-logs", "/api/room-assignments", "/api/room-assignments/assign-manual", "/api/room-assignments/assign-auto", "/api/room-assignments/move-out", "/api/roles", "/api/permissions", "/api/navigations", "/api/notifications", "/api/notifications/multi", "/api/invoices", "/api/invoices/*/confirm-payment", "/api/users/me/tickets", "/api/users/me/tickets/*/comments", "/api/users/me/tickets/*/confirm", "/api/users/me/tickets/*/request-rework", "/api/users/me/tickets/*/reopen-requests", "/api/tickets/*/claim", "/api/tickets/*/resolve", "/api/tickets/*/comments", "/api/tickets/*/reopen-requests/*/review").authenticated()
                                                .requestMatchers(HttpMethod.PUT, "/api/building-nodes/*", "/api/node-types/*", "/api/room-assignments/*", "/api/roles/*", "/api/permissions/*", "/api/navigations/*", "/api/tickets/*/assignees").authenticated()
                                                .requestMatchers(HttpMethod.PATCH, "/api/users/toggle/*", "/api/users/me/documents/*/status", "/api/transfer-request/*/status", "/api/tickets/*/sla-deadlines", "/api/tickets/*/status", "/api/tickets/*/priority", "/api/tickets/*/due-date").authenticated()
                                                .requestMatchers(HttpMethod.DELETE, "/api/users/*", "/api/building-nodes/*", "/api/node-types/*", "/api/announcements/*", "/api/room-assignments/*", "/api/roles/*", "/api/permissions/*", "/api/navigations/*", "/api/transfer-request/*", "/api/ticket-attachments/*").authenticated()
                                                .anyRequest().denyAll())
                                .oauth2Login(oauth2 -> oauth2
                                                .authorizationEndpoint(authorization -> authorization
                                                                .authorizationRequestRepository(
                                                                                cookieAuthorizationRequestRepository))
                                                .userInfoEndpoint(ui -> ui.userService(customOAuth2UserService))
                                                .successHandler(successHandler)
                                                .failureHandler(failureHandler))
                                // Stateless session
                                .sessionManagement(session -> session
                                                .sessionCreationPolicy(SessionCreationPolicy.STATELESS))

                                // Xử lý lỗi
                                .exceptionHandling(ex -> ex
                                                .authenticationEntryPoint(jwtAuthEntryPoint)
                                                .accessDeniedHandler(jwtAccessDeniedHandler))

                                // Auth provider & filter
                                .authenticationProvider(authenticationProvider)
                                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);

                return http.build();
        }

        @Bean
        public CorsConfigurationSource corsConfigurationSource() {
                CorsConfiguration config = new CorsConfiguration();
                
                // Cho phép tất cả các Origin (hỗ trợ cả IP LAN, localhost, Radmin VPN, mọi port và giao thức http/https)
                // setAllowedOriginPatterns tương thích hoàn toàn với setAllowCredentials(true)
                config.setAllowedOriginPatterns(List.of("*"));

                // Cho phép tất cả các HTTP Methods phổ biến bao gồm OPTIONS (Preflight)
                config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS", "HEAD"));

                // Cho phép tất cả các Headers mà browser/frontend gửi lên
                config.setAllowedHeaders(List.of("*"));

                // Cho phép frontend đọc các Headers phản hồi
                config.setExposedHeaders(List.of("Authorization", "Set-Cookie"));

                config.setAllowCredentials(true);
                config.setMaxAge(3600L);

                UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
                source.registerCorsConfiguration("/**", config);
                return source;
        }
}
