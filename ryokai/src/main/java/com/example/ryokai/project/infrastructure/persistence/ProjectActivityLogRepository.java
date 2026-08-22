package com.example.ryokai.project.infrastructure.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import com.example.ryokai.project.domain.ProjectActivityLog;

public interface ProjectActivityLogRepository extends JpaRepository<ProjectActivityLog, Long> {
    Page<ProjectActivityLog> findByProjectIdOrderByCreatedAtDesc(Long projectId, Pageable pageable);
}
