package com.example.DormlyBackend.exception.handler;

import com.example.DormlyBackend.configuration.TraceIdProvider;
import com.example.DormlyBackend.dto.response.ApiResponse;
import com.example.DormlyBackend.exception.code.ErrorCode;
import com.example.DormlyBackend.exception.factory.ExceptionFactory;
import com.example.DormlyBackend.exception.model.BaseException;
import com.example.DormlyBackend.exception.model.BusinessException;
import com.example.DormlyBackend.exception.model.ResourceNotFoundException;
import com.example.DormlyBackend.exception.model.ValidationException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.access.AccessDeniedException;
@RestControllerAdvice
@Slf4j
@RequiredArgsConstructor
public class GlobalExceptionHandler {

    private final TraceIdProvider traceIdProvider;


    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotFound(ResourceNotFoundException ex) {
        log.warn("Resource not found [traceId={}]: {}", traceId(), ex.getFormattedMessage());
        return buildError(ex);
    }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusiness(BusinessException ex) {
        log.warn("Business error [traceId={}]: {}", traceId(), ex.getFormattedMessage());
        return buildError(ex);
    }

    @ExceptionHandler(ValidationException.class)
    public ResponseEntity<ApiResponse<List<FieldErrorDto>>> handleValidation(ValidationException ex) {

        var fieldErrors = ex.getFieldErrors().stream()
                .map(e -> new FieldErrorDto(
                        e.field(),
                        e.message(),
                        e.rejectedValue()
                ))
                .toList();

        var body = ApiResponse.<List<FieldErrorDto>>builder()
                .code(ex.getErrorCode().getHttpStatus().value())
                .message(ex.getFormattedMessage())
                .errorCode(ex.getErrorCode().getCode())
                .result(fieldErrors)
                .build();

        return ResponseEntity.badRequest().body(body);
    }

    /**
     * Maps a request body that cannot be parsed (malformed JSON, unknown enum value, wrong type,
     * missing body) to {@code 400 INVALID_REQUEST} instead of letting it fall to the 500 handler.
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleUnreadableBody(HttpMessageNotReadableException ex) {
        log.warn("Unreadable request body [traceId={}]: {}", traceId(), ex.getMessage());
        return buildError(ExceptionFactory.business(ErrorCode.INVALID_REQUEST));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<List<FieldErrorDto>>> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex) {

        var fieldErrors = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> new FieldErrorDto(
                        e.getField(),
                        e.getDefaultMessage(),
                        e.getRejectedValue()
                ))
                .toList();

        var body = ApiResponse.<List<FieldErrorDto>>builder()
                .code(HttpStatus.BAD_REQUEST.value())
                .message("Validation failed")
                .errorCode(ErrorCode.INVALID_REQUEST.getCode())
                .result(fieldErrors)
                .build();

        return ResponseEntity.badRequest().body(body);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception ex) {
        log.error("Unexpected error [traceId={}]", traceId(), ex);
        var body = ApiResponse.<Void>builder()
                .code(HttpStatus.INTERNAL_SERVER_ERROR.value())
                .message(ErrorCode.INTERNAL_SERVER_ERROR.getMessageTemplate())
                .errorCode(ErrorCode.INTERNAL_SERVER_ERROR.getCode())
                .build();
        return ResponseEntity.internalServerError().body(body);
    }

    @ExceptionHandler({AuthorizationDeniedException.class, AccessDeniedException.class})
    public ResponseEntity<ApiResponse<Void>> handleAccessDenied(RuntimeException ex) {
        log.warn("Access denied [traceId={}]: {}", traceId(), ex.getMessage());
        var body = ApiResponse.<Void>builder()
                .code(HttpStatus.FORBIDDEN.value())
                .message("Access Denied")
                .errorCode(ErrorCode.FORBIDDEN.getCode())
                .build();
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(body);
    }

    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiResponse<Void>> handleMaxUploadSizeExceeded(org.springframework.web.multipart.MaxUploadSizeExceededException ex) {
        log.warn("Max upload size exceeded [traceId={}]: {}", traceId(), ex.getMessage());
        var body = ApiResponse.<Void>builder()
                .code(HttpStatus.PAYLOAD_TOO_LARGE.value())
                .message("Upload payload size limit exceeded")
                .build();
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(body);
    }

    private ResponseEntity<ApiResponse<Void>> buildError(BaseException ex) {
        var body = ApiResponse.<Void>builder()
                .code(ex.getErrorCode().getHttpStatus().value())
                .message(ex.getFormattedMessage())
                .errorCode(ex.getErrorCode().getCode())
                .build();
        return ResponseEntity.status(ex.getErrorCode().getHttpStatus()).body(body);
    }

    public record FieldErrorDto(String field, String message, Object rejectedValue) {}

    private String traceId() {
        return traceIdProvider.current();
    }

}
