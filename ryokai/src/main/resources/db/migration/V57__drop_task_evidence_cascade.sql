-- V57: Remove ON DELETE CASCADE from task_evidence.task_id FK
--
-- Rationale (audit W14-C1/W14-C2): TaskEvidence is append-only and soft-deletable
-- for audit continuity (TaskEvidence.deleted / deletedAt). V38 created the FK as
-- `REFERENCES tasks(id) ON DELETE CASCADE`, so deleting a Task hard-deleted all of
-- its evidence rows, destroying the audit trail. The JPA-side cascade was already
-- removed (Task.evidence has no cascade); this migration aligns the database.
--
-- Behavior after migration: deleting a Task that still has evidence rows now fails
-- with a FK violation instead of silently destroying evidence. Services must
-- soft-delete evidence first (TaskEvidenceRepository.deleteByTask_Id is a soft
-- DELETE UPDATE), which is exactly what the application layer now does.
--
-- The V38 FK was created inline without an explicit name, so PostgreSQL generated
-- one (typically task_evidence_task_id_fkey). We resolve it dynamically via
-- pg_constraint to avoid depending on the generated name.

DO $$
DECLARE
    fk_name TEXT;
BEGIN
    SELECT conname INTO fk_name
    FROM pg_constraint
    WHERE conrelid = 'task_evidence'::regclass
      AND contype = 'f'
      AND confrelid = 'tasks'::regclass
      AND pg_get_constraintdef(oid) LIKE '%ON DELETE CASCADE%'
    ORDER BY conname
    LIMIT 1;

    IF fk_name IS NOT NULL THEN
        EXECUTE format('ALTER TABLE task_evidence DROP CONSTRAINT %I', fk_name);
    END IF;

    -- Re-add the FK without CASCADE, with an explicit stable name.
    -- task_id stays NOT NULL: evidence always belongs to a task; only the
    -- cascade-delete behavior is removed.
    EXECUTE 'ALTER TABLE task_evidence ADD CONSTRAINT task_evidence_task_id_fkey ' ||
            'FOREIGN KEY (task_id) REFERENCES tasks(id)';
END $$;
