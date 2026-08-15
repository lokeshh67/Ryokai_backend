package com.example.taskflow.crew.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Provisions a GitHub collaborator invite for a shared repo. */
public record RepoInviteRequest(@NotBlank String repoFullName, @NotNull Long inviteeUserId) {
}
