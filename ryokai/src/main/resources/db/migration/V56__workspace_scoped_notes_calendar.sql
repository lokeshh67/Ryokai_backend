-- V56: Workspace-scoped Notes & Calendar Events
-- Notes and calendar events become per-workspace features:
--   personal (user_id only), organization (organization_id), crew (crew_id).
-- All scopes nullable so personal records stay untouched; exactly one workspace
-- dimension is set per row at the application layer.
--
-- notes / calendar_events are Hibernate-managed (created by ddl-auto=update after
-- Flyway, already including these columns in the entity mapping), so on a fresh
-- replay this migration is a no-op; it only does work against a legacy live schema.

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.tables
               WHERE table_schema = 'public' AND table_name = 'notes') THEN
        ALTER TABLE notes ADD COLUMN IF NOT EXISTS organization_id BIGINT NULL;
        ALTER TABLE notes ADD COLUMN IF NOT EXISTS crew_id BIGINT NULL;

        ALTER TABLE notes
            ADD CONSTRAINT fk_note_organization
            FOREIGN KEY (organization_id) REFERENCES organizations (id);
        ALTER TABLE notes
            ADD CONSTRAINT fk_note_crew
            FOREIGN KEY (crew_id) REFERENCES crews (id);

        CREATE INDEX IF NOT EXISTS idx_note_organization_updated
            ON notes (organization_id, updated_at DESC);
        CREATE INDEX IF NOT EXISTS idx_note_crew_updated
            ON notes (crew_id, updated_at DESC);

        CREATE TABLE IF NOT EXISTS note_tags (
            note_id BIGINT NOT NULL,
            tag     VARCHAR(50) NOT NULL,
            CONSTRAINT fk_note_tags_note
                FOREIGN KEY (note_id) REFERENCES notes (id) ON DELETE CASCADE,
            PRIMARY KEY (note_id, tag)
        );
        CREATE INDEX IF NOT EXISTS idx_note_tags_tag ON note_tags (tag);
    END IF;

    IF EXISTS (SELECT 1 FROM information_schema.tables
               WHERE table_schema = 'public' AND table_name = 'calendar_events') THEN
        ALTER TABLE calendar_events ADD COLUMN IF NOT EXISTS organization_id BIGINT NULL;
        ALTER TABLE calendar_events ADD COLUMN IF NOT EXISTS crew_id BIGINT NULL;

        ALTER TABLE calendar_events
            ADD CONSTRAINT fk_calendar_event_organization
            FOREIGN KEY (organization_id) REFERENCES organizations (id);
        ALTER TABLE calendar_events
            ADD CONSTRAINT fk_calendar_event_crew
            FOREIGN KEY (crew_id) REFERENCES crews (id);

        CREATE INDEX IF NOT EXISTS idx_calendar_event_organization_start
            ON calendar_events (organization_id, start_time);
        CREATE INDEX IF NOT EXISTS idx_calendar_event_crew_start
            ON calendar_events (crew_id, start_time);
    END IF;
END $$;
