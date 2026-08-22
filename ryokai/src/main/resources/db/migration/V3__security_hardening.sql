ALTER TABLE refresh_tokens ADD COLUMN token_hash VARCHAR(128) NOT NULL DEFAULT '';
ALTER TABLE refresh_tokens ADD COLUMN token_id UUID;
ALTER TABLE refresh_tokens ADD COLUMN used BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE refresh_tokens ADD COLUMN used_at TIMESTAMP;
ALTER TABLE refresh_tokens ADD COLUMN device_info VARCHAR(500);

CREATE INDEX idx_refresh_tokens_token_hash ON refresh_tokens(token_hash);

-- Ensure the description column exists before it is used below
ALTER TABLE roles ADD COLUMN IF NOT EXISTS description VARCHAR(255);

-- Insert SUPER_ADMIN role if it does not exist
INSERT INTO roles (name, description)
SELECT 'SUPER_ADMIN', 'Super Administrator with all permissions'
WHERE NOT EXISTS (SELECT 1 FROM roles WHERE name = 'SUPER_ADMIN');

-- Backfill description for an existing SUPER_ADMIN row
UPDATE roles SET description = 'Super Administrator with all permissions' WHERE name = 'SUPER_ADMIN';
