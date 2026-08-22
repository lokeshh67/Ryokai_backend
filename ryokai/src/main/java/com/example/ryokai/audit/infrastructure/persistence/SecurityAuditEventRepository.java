package com.example.ryokai.audit.infrastructure.persistence;

import com.example.ryokai.audit.domain.SecurityAuditEvent;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SecurityAuditEventRepository extends JpaRepository<SecurityAuditEvent, Long> {
}
