-- V61: Projects <-> GitHub repository links (many-to-many join).
-- Projects can link connected GitHub repos; linking is validated against
-- repository_connections (V60). linked_at allows future audit/ordering.

CREATE TABLE project_repository_links (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    repo_full_name VARCHAR(510) NOT NULL,
    linked_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uq_project_repo UNIQUE (project_id, repo_full_name)
);
CREATE INDEX idx_prl_project ON project_repository_links(project_id);
CREATE INDEX idx_prl_repo ON project_repository_links(repo_full_name);