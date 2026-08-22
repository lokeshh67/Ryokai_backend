package com.example.ryokai.audit.infrastructure.persistence;

import com.example.ryokai.audit.domain.AuditEvent;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditEventRepository extends JpaRepository<AuditEvent, Long> {
}
