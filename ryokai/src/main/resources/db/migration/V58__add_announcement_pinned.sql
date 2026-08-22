-- V58: Add pinned column to announcements
-- W11-007: The ER model documents a pinned/featured boolean on announcements,
-- but the entity + table lacked it. The ANNOUNCEMENT_PIN permission already
-- exists (V49); this migration aligns the table with the documented model.
-- announcements is Hibernate-managed (created by ddl-auto=update after Flyway),
-- so guard against it not existing yet in a fresh replay.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.tables
               WHERE table_schema = 'public' AND table_name = 'announcements') THEN
        ALTER TABLE announcements ADD COLUMN IF NOT EXISTS pinned BOOLEAN NOT NULL DEFAULT FALSE;
    END IF;
END $$;
