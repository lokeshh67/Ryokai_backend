package com.example.ryokai.audit.domain;

public enum AuditEventSource {
    API,
    SYSTEM,
    SCHEDULER,
    IMPORT,
    WEBSOCKET,
    MIGRATION,
    WEBHOOK
}
