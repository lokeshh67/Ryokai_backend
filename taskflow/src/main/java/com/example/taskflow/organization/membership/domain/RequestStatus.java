package com.example.taskflow.organization.membership.domain;

/**
 * Shared lifecycle status for leave and exit (offboarding) requests.
 *
 * Consolidated from the previous duplicate enums
 * {@code LeaveRequest.LeaveRequestStatus} (PENDING/APPROVED/REJECTED/CANCELLED)
 * and {@code ExitRequest.ExitRequestStatus} (superset adding
 * OFFBOARDING/COMPLETED). Both tables store the value as VARCHAR via
 * {@code @Enumerated(EnumType.STRING)}, so this consolidation is DB-transparent
 * (audit W20-001).
 *
 * <p>Leave requests only ever use {@link #PENDING}, {@link #APPROVED},
 * {@link #REJECTED}, {@link #CANCELLED}; the OFFBOARDING/COMPLETED states are
 * exit-lifecycle states.
 */
public enum RequestStatus {
    PENDING,
    APPROVED,
    OFFBOARDING,
    COMPLETED,
    REJECTED,
    CANCELLED
}
