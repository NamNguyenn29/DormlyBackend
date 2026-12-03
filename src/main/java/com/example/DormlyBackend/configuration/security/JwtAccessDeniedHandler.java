package com.example.DormlyBackend.configuration.security;

import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

@Component
public class JwtAccessDeniedHandler implements AccessDeniedHandler {

    @Override
    public void handle(HttpServletRequest req, HttpServletResponse res,
            AccessDeniedException ex) throws IOException {
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.setStatus(HttpServletResponse.SC_FORBIDDEN);
        String path = req.getRequestURI().substring(req.getContextPath().length());
        if (path.equals("/api/incidents") || path.startsWith("/api/incidents/")
                || path.equals("/api/users/me/incidents") || path.startsWith("/api/users/me/incidents/")) {
            res.getWriter().write("{\"code\":403,\"errorCode\":\"ICD-002\",\"message\":\"Access denied\"}");
            return;
        }
        res.getWriter().write("{\"error\": \"Forbidden\", \"message\": \""
                + ex.getMessage() + "\"}");
    }
}