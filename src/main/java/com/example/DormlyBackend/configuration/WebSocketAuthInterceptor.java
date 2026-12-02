package com.example.DormlyBackend.configuration;

import com.example.DormlyBackend.exception.factory.ExceptionFactory;
import com.example.DormlyBackend.service.JwtService;
import com.example.DormlyBackend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class WebSocketAuthInterceptor implements ChannelInterceptor {

    private final JwtService jwtService;
    private final UserRepository userRepository;

    @Override
    public Message<?> preSend(
            Message<?> message,
            MessageChannel channel
    ) {

        StompHeaderAccessor accessor = MessageHeaderAccessor
                .getAccessor(message, StompHeaderAccessor.class);

        if (StompCommand.CONNECT.equals(accessor.getCommand())) {

            String authHeader =
                    accessor.getFirstNativeHeader("Authorization");

            if (authHeader == null ||
                    !authHeader.startsWith("Bearer ")) {

                throw new IllegalArgumentException("Missing JWT");
            }

            String token = authHeader.substring(7);

            try {

                String username =
                        jwtService.extractUsername(token);


                boolean valid =
                        jwtService.isTokenValid(token, username);

                if (!valid) {
                    throw new IllegalArgumentException("Invalid JWT");
                }

                UsernamePasswordAuthenticationToken authentication =
                        new UsernamePasswordAuthenticationToken(
                                username,
                                null,
                                List.of()
                        );


                accessor.setUser(authentication);

                log.info("WS CONNECTED USER = {}", username);

            } catch (Exception e) {

                log.error("WS AUTH FAILED", e);

                throw new IllegalArgumentException("Invalid JWT");
            }
        }

        if (StompCommand.SEND.equals(accessor.getCommand())) {
            throw new IllegalArgumentException("Client messages to broker destinations are forbidden");
        }

        if (StompCommand.SUBSCRIBE.equals(accessor.getCommand())) {
            String destination = accessor.getDestination();
            if (destination != null && (destination.startsWith("/topic/ticket") || destination.startsWith("/topic/tickets"))) {
                log.warn("Rejected unauthorized subscription to ticket topic: {}", destination);
                throw new IllegalArgumentException("Arbitrary subscription to ticket topics is forbidden");
            }
            if (accessor.getUser() == null || !("/topic/notifications".equals(destination)
                    || "/user/queue/notifications".equals(destination))) {
                throw new IllegalArgumentException("Subscription is forbidden");
            }
            boolean allowed = userRepository.findByEmailWithRolesAndPermissions(accessor.getUser().getName())
                    .map(user -> user.getRoles().stream().anyMatch(role ->
                            "USER".equalsIgnoreCase(role.getName()) || "ADMIN".equalsIgnoreCase(role.getName())
                                    || "STAFF".equalsIgnoreCase(role.getName())))
                    .orElse(false);
            if (!allowed) {
                throw new IllegalArgumentException("Subscription is forbidden");
            }
        }

        return message;
    }
}