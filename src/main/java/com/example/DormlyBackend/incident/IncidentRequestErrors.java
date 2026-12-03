package com.example.DormlyBackend.incident;

import com.example.DormlyBackend.dto.response.ApiResponse;
import com.example.DormlyBackend.exception.code.ErrorCode;
import org.springframework.core.annotation.Order;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@Order(-1)
@RestControllerAdvice(basePackageClasses = IncidentController.class)
class IncidentRequestErrors {
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ApiResponse<Void>> malformed() {
        return ResponseEntity.badRequest().body(ApiResponse.<Void>builder().code(400)
                .errorCode(ErrorCode.INCIDENT_INVALID.getCode()).message("Invalid incident request").build());
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ApiResponse<Void>> forbidden() {
        return ResponseEntity.status(403).body(ApiResponse.<Void>builder().code(403)
                .errorCode(ErrorCode.INCIDENT_FORBIDDEN.getCode()).message("Access denied").build());
    }
}
