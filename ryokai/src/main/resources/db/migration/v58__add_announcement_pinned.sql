-- V58: Add pinned column to announcements
-- W11-007: The ER model documents a pinned/featured boolean on announcements,
-- but the entity + table lacked it. The ANNOUNCEMENT_PIN permission already
-- exists (V49); this migration aligns the table with the documented model.
ALTER TABLE announcements ADD COLUMN pinned BOOLEAN NOT NULL DEFAULT FALSE;
