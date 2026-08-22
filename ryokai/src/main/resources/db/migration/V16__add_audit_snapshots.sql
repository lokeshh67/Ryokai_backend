-- BIZ-015: Audit snapshots
ALTER TABLE task_status_history ADD COLUMN assignee_username_snapshot VARCHAR(50);
ALTER TABLE task_status_history ADD COLUMN creator_username_snapshot VARCHAR(50);

-- Backfill legacy TaskTemplate priority.
-- task_templates is only created later (V20) in a fresh replay, so guard against
-- its absence — the backfill is only meaningful when replaying over an old live schema.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.tables
               WHERE table_schema = 'public' AND table_name = 'task_templates') THEN
        UPDATE task_templates SET default_priority = 'NORMAL' WHERE default_priority = 'MEDIUM';
    END IF;
END $$;
