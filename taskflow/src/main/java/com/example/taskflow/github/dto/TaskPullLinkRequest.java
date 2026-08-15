package com.example.taskflow.github.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Links the task identified by the URL to a mirrored pull request. */
public record TaskPullLinkRequest(
        @NotBlank String repoFullName,
        @NotNull Integer prNumber) {
}
