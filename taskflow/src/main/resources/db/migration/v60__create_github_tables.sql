-- V60: GitHub App module — installations, repo connections, synced PRs/commits, webhook log.
-- The GitHub App "mini GitHub" feature: webhooks push events in, PR/commit data is
-- served from these tables (fast, filterable), live GitHub API only for detail views.

CREATE TABLE github_installations (
    id BIGSERIAL PRIMARY KEY,
    installation_id BIGINT NOT NULL UNIQUE,
    account_type VARCHAR(20) NOT NULL,
    account_login VARCHAR(255) NOT NULL,
    account_id BIGINT,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE TABLE repository_connections (
    id BIGSERIAL PRIMARY KEY,
    installation_id BIGINT NOT NULL REFERENCES github_installations(id) ON DELETE CASCADE,
    owner VARCHAR(255) NOT NULL,
    name VARCHAR(255) NOT NULL,
    full_name VARCHAR(510) NOT NULL UNIQUE,
    is_private BOOLEAN NOT NULL DEFAULT false,
    default_branch VARCHAR(255),
    permissions_json TEXT,
    synced_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT now()
);
CREATE INDEX idx_repo_conn_installation ON repository_connections(installation_id);

CREATE TABLE github_pull_requests (
    id BIGSERIAL PRIMARY KEY,
    repo_full_name VARCHAR(510) NOT NULL,
    pr_number INTEGER NOT NULL,
    title TEXT NOT NULL,
    state VARCHAR(20) NOT NULL,
    author_login VARCHAR(255),
    html_url TEXT,
    draft BOOLEAN NOT NULL DEFAULT false,
    head_sha VARCHAR(64),
    base_branch VARCHAR(255),
    additions INTEGER DEFAULT 0,
    deletions INTEGER DEFAULT 0,
    changed_files INTEGER DEFAULT 0,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    merged_at TIMESTAMP,
    CONSTRAINT uq_github_pr UNIQUE (repo_full_name, pr_number)
);
CREATE INDEX idx_github_pr_repo ON github_pull_requests(repo_full_name, pr_number DESC);

CREATE TABLE github_commits (
    id BIGSERIAL PRIMARY KEY,
    repo_full_name VARCHAR(510) NOT NULL,
    sha VARCHAR(64) NOT NULL,
    message TEXT,
    author_name VARCHAR(255),
    author_email VARCHAR(255),
    author_login VARCHAR(255),
    avatar_url TEXT,
    html_url TEXT,
    branch VARCHAR(255),
    committed_at TIMESTAMP,
    CONSTRAINT uq_github_commit UNIQUE (repo_full_name, sha)
);
CREATE INDEX idx_github_commit_repo ON github_commits(repo_full_name, committed_at DESC);

CREATE TABLE github_webhook_events (
    id BIGSERIAL PRIMARY KEY,
    delivery_id VARCHAR(64) NOT NULL UNIQUE,
    event_type VARCHAR(50) NOT NULL,
    action VARCHAR(50),
    payload_json TEXT,
    processed BOOLEAN NOT NULL DEFAULT false,
    received_at TIMESTAMP NOT NULL DEFAULT now()
);
