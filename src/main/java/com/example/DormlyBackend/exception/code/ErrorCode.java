package com.example.DormlyBackend.exception.code;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

import java.text.MessageFormat;

@Getter
@RequiredArgsConstructor
public enum ErrorCode {

    // --- Common ---
    INTERNAL_SERVER_ERROR("ERR-000", HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error occurred"),
    INVALID_REQUEST("ERR-001", HttpStatus.BAD_REQUEST, "Invalid request"),
    RESOURCE_NOT_FOUND("ERR-002", HttpStatus.NOT_FOUND, "{0} not found"),
    UNAUTHORIZED("ERR-003", HttpStatus.UNAUTHORIZED, "Authentication required"),
    FORBIDDEN("ERR-004", HttpStatus.FORBIDDEN, "Access denied"),

    // --- Domain-specific ---
    USER_NOT_FOUND("USR-001", HttpStatus.NOT_FOUND, "User not found"),
    USER_ALREADY_EXISTS("USR-002", HttpStatus.CONFLICT, "User with email {0} already exists"),

    //
    PASSWORD_NOT_EQUAL("ERR-005", HttpStatus.BAD_REQUEST, "New password and confirm password must be equal"),
    WRONG_PASSWORD("ERR-006", HttpStatus.BAD_REQUEST, "Wrong password"),
    EMAIL_SEND_FAILED("ERR-007", HttpStatus.BAD_REQUEST, "Failed to send email"),

    // --- Ticket support ---
    TICKET_NOT_FOUND("TKT-001", HttpStatus.NOT_FOUND, "Ticket not found"),
    TICKET_INVALID_TRANSITION("TKT-002", HttpStatus.BAD_REQUEST, "Cannot move a ticket from {0} to {1}"),
    TICKET_RESOLUTION_NOTE_REQUIRED("TKT-003", HttpStatus.BAD_REQUEST, "A resolution note is required to {0} a ticket"),
    TICKET_ASSIGNEE_NOT_STAFF("TKT-004", HttpStatus.BAD_REQUEST, "User {0} is not an admin or staff member"),
    TICKET_ATTACHMENT_LIMIT("TKT-005", HttpStatus.BAD_REQUEST, "At most {0} attachments are allowed"),
    TICKET_ATTACHMENT_TYPE("TKT-006", HttpStatus.BAD_REQUEST, "Unsupported attachment type: {0}"),
    TICKET_ATTACHMENT_TOO_LARGE("TKT-007", HttpStatus.PAYLOAD_TOO_LARGE, "Attachment exceeds the {0}MB limit"),
    TICKET_CLOSED_TO_COMMENTS("TKT-008", HttpStatus.BAD_REQUEST, "This ticket is settled and takes no further comments"),
    TICKET_ACCESS_DENIED("TKT-009", HttpStatus.FORBIDDEN, "You do not have access to this ticket"),
    TICKET_REASON_REQUIRED("TKT-010", HttpStatus.BAD_REQUEST, "Reason is required and must be 10-4000 characters"),
    TICKET_VERSION_REQUIRED("TKT-011", HttpStatus.BAD_REQUEST, "expectedVersion is required"),
    TICKET_IDEMPOTENCY_KEY_REQUIRED("TKT-012", HttpStatus.BAD_REQUEST, "Idempotency-Key header is required"),
    TICKET_ACTION_FORBIDDEN("TKT-013", HttpStatus.FORBIDDEN, "Action is forbidden for current role or assignment"),
    TICKET_VERSION_CONFLICT("TKT-014", HttpStatus.CONFLICT, "Ticket version conflict, please reload"),
    TICKET_ACTION_CONFLICT("TKT-015", HttpStatus.CONFLICT, "Ticket state or assignment has changed"),
    TICKET_REOPEN_WINDOW_EXPIRED("TKT-016", HttpStatus.CONFLICT, "Reopen window has expired"),
    TICKET_REOPEN_ALREADY_REQUESTED("TKT-017", HttpStatus.CONFLICT, "A reopen request was already submitted for this closure"),
    TICKET_IDEMPOTENCY_CONFLICT("TKT-018", HttpStatus.CONFLICT, "Idempotency key reused with different parameters"),
    TICKET_EVIDENCE_LOCKED("TKT-019", HttpStatus.CONFLICT, "Attachment is locked as resolution/rework/reopen evidence"),
    TICKET_AWAITING_CONVERSION("TKT-020", HttpStatus.CONFLICT, "This ticket has not been converted to the current ticket flow yet"),

    // --- Incidents ---
    INCIDENT_INVALID("ICD-001", HttpStatus.BAD_REQUEST, "{0}"),
    INCIDENT_FORBIDDEN("ICD-002", HttpStatus.FORBIDDEN, "Access denied"),
    INCIDENT_NOT_FOUND("ICD-003", HttpStatus.NOT_FOUND, "{0} not found"),
    INCIDENT_VERSION_CONFLICT("ICD-004", HttpStatus.CONFLICT, "Incident version conflict, please reload"),
    INCIDENT_STATE_CONFLICT("ICD-005", HttpStatus.CONFLICT, "{0}"),
    INCIDENT_LINK_CONFLICT("ICD-006", HttpStatus.CONFLICT, "Cannot link ticket {0}"),
    INCIDENT_IDEMPOTENCY_CONFLICT("ICD-007", HttpStatus.CONFLICT, "Idempotency key reused with different parameters"),

    INVOICE_ALREADY_PAID("INV-001", HttpStatus.CONFLICT, "Invoice {0} has already been paid"),

    // --- Room assignment and transfer ---
    ROOM_ALLOCATION_BUSY("ROOM-001", HttpStatus.CONFLICT, "Room allocation is busy, please retry"),
    TRANSFER_ALREADY_PROCESSED("TRF-001", HttpStatus.CONFLICT, "Transfer request has already been processed"),
    TRANSFER_NOT_APPROVED("TRF-002", HttpStatus.CONFLICT, "Only an approved transfer request can be executed"),
    TRANSFER_TARGET_REQUIRED("TRF-003", HttpStatus.BAD_REQUEST, "toRoomId is required to execute this transfer"),
    TRANSFER_ALREADY_MOVED("TRF-004", HttpStatus.CONFLICT, "This request already moved the student to another room");


    private final String code;
    private final HttpStatus httpStatus;
    private final String messageTemplate;

    public String formatMessage(Object... args) {
        return MessageFormat.format(messageTemplate, args);
    }
}