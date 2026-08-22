-- V65: RepoInvitation.Status.REMOVED - repo owners can revoke an accepted
-- GitHub collaborator; the invitation row keeps a REMOVED state (audit + the
-- unique key keeps the member from being re-invited twice while removed).
ALTER TABLE repo_invitations DROP CONSTRAINT IF EXISTS repo_invitations_status_check;
ALTER TABLE repo_invitations ADD CONSTRAINT repo_invitations_status_check
    CHECK (status IN ('PENDING', 'ACCEPTED', 'FAILED', 'REMOVED'));
