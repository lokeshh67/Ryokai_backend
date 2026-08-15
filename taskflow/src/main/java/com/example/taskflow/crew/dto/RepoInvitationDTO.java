package com.example.taskflow.crew.dto;

import java.time.LocalDateTime;

/** A GitHub collaborator invite issued for a shared repo, with its status. */
public record RepoInvitationDTO(
        Long id,
        Long projectId,
        String repoFullName,
        Long inviteeUserId,
        String inviteeGithubLogin,
        String status,
        LocalDateTime invitedAt) {
}
