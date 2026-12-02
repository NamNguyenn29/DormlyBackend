package com.example.DormlyBackend.enums;

/**
 * Whether an approved transfer request has actually moved the student. Independent of
 * {@link TransferRequestStatus}, which only records the staff decision.
 */
public enum TransferExecutionStatus {
    /** Approved, not moved yet. */
    WAITING,
    /** The student is in the target room. */
    MOVED,
    /** The last attempt was refused; the request may be executed again. */
    FAILED
}
