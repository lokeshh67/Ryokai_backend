package com.example.taskflow.github.dto;

import jakarta.validation.constraints.NotBlank;

/** Create a branch from an existing base branch. */
public record BranchCreateRequest(
        @NotBlank String name,
        @NotBlank String base) {
}
