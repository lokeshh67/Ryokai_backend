-- V59: OAuth accounts for Google / GitHub login (OAuth 2.0 authorization-code flow).
-- One row per (provider, provider_user_id) link to a local user. A user can have
-- multiple rows (e.g. Google + GitHub) mapping to the same users.id.
CREATE TABLE oauth_accounts (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    provider VARCHAR(20) NOT NULL,
    provider_user_id VARCHAR(255) NOT NULL,
    provider_email VARCHAR(255),
    -- Reserved for the upcoming GitHub App module (installation/user tokens).
    -- Not populated by the login flow; encrypted storage to be added with the App phase.
    access_token TEXT,
    refresh_token TEXT,
    token_expires_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uq_oauth_provider_user UNIQUE (provider, provider_user_id)
);

CREATE INDEX idx_oauth_accounts_user_id ON oauth_accounts(user_id);
