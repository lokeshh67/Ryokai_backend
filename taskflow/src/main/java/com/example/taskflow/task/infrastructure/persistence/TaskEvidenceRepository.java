package com.example.taskflow.task.infrastructure.persistence;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.example.taskflow.task.domain.model.TaskEvidence;

public interface TaskEvidenceRepository extends JpaRepository<TaskEvidence, Long> {

    // Evidence is soft-deletable for audit continuity: every business query
    // must exclude rows that were soft-deleted (deleted = true).
    @Query("SELECT e FROM TaskEvidence e WHERE e.task.id = :taskId AND e.deleted = false")
    List<TaskEvidence> findByTask_Id(@Param("taskId") Long taskId);

    @Query("SELECT e FROM TaskEvidence e WHERE e.addedBy.id = :userId AND e.deleted = false")
    List<TaskEvidence> findByAddedBy_Id(@Param("userId") Long userId);

    /**
     * Soft-deletes (marks deleted) every non-deleted evidence row of a task.
     * Intentionally NOT a physical delete: evidence rows are append-only for
     * audit continuity and must survive Task deletion. deletedBy stays null in
     * this bulk path (no actor available); the per-evidence delete flow in
     * TaskEvidenceService records the acting user.
     */
    @Modifying
    @Query("UPDATE TaskEvidence e SET e.deleted = true, e.deletedAt = CURRENT_TIMESTAMP " +
           "WHERE e.task.id = :taskId AND e.deleted = false")
    void deleteByTask_Id(@Param("taskId") Long taskId);

    // Used by the submitTask evidence-requirement check: only non-deleted
    // evidence counts toward the requirement.
    long countByTaskIdAndDeletedFalse(Long taskId);
}
