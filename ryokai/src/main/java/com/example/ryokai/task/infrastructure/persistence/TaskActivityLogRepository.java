package com.example.ryokai.task.infrastructure.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import com.example.ryokai.task.domain.model.TaskActivityLog;

public interface TaskActivityLogRepository extends JpaRepository<TaskActivityLog, Long> {
    Page<TaskActivityLog> findByTaskIdOrderByCreatedAtDesc(Long taskId, Pageable pageable);
}
