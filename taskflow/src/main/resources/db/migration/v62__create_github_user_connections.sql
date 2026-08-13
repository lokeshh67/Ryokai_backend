-- Per-user GitHub account connections (Linear-style personal authorization).
-- One GitHub App installation per workspace stays global; each Ryokai user
-- separately authorizes their own GitHub identity via OAuth. Every GitHub
-- surface (repos, PRs, commits, project links) is scoped through this table.

CREATE TABLE github_user_connections (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    github_user_id BIGINT NOT NULL,
    github_login VARCHAR(255) NOT NULL,
    access_token TEXT NOT NULL,
    token_scope VARCHAR(255),
    connected_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uq_github_user_connections_user UNIQUE (user_id),
    CONSTRAINT uq_github_user_connections_ghid UNIQUE (github_user_id)
);

CREATE INDEX idx_github_user_connections_user ON github_user_connections(user_id);
