package com.example.taskflow.crew.dto;

import jakarta.validation.constraints.NotBlank;

/** Shares the caller's own connected repo into a crew project. */
public record RepoShareRequest(@NotBlank String repoFullName) {
}
