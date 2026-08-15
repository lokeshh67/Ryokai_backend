-- V63: Crew federated repo sharing + GitHub collaborator invitations.
-- A crew member shares THEIR OWN connected repo into a crew project
-- (crew_repo_shares - federated model, one owner per share). repo_invitations
-- tracks GitHub collaborator invites issued to project collaborators so they
-- can work on the repo directly (GitHub emails the invite automatically).

CREATE TABLE crew_repo_shares (
    id BIGSERIAL PRIMARY KEY,
    crew_id BIGINT NOT NULL REFERENCES crews(id) ON DELETE CASCADE,
    project_id BIGINT NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    repo_full_name VARCHAR(510) NOT NULL,
    owner_user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    shared_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uq_crew_share_project_repo UNIQUE (project_id, repo_full_name)
);
CREATE INDEX idx_crew_shares_crew ON crew_repo_shares(crew_id);
CREATE INDEX idx_crew_shares_project ON crew_repo_shares(project_id);

CREATE TABLE repo_invitations (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    repo_full_name VARCHAR(510) NOT NULL,
    invitee_user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    github_invitation_id VARCHAR(64),
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    invited_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uq_repo_invite UNIQUE (project_id, repo_full_name, invitee_user_id)
);
CREATE INDEX idx_repo_invites_project ON repo_invitations(project_id);
CREATE INDEX idx_repo_invites_invitee ON repo_invitations(invitee_user_id);
