package com.example.ryokai.github.dto;

import jakarta.validation.constraints.NotBlank;

/** Create a branch from an existing base branch. */
public record BranchCreateRequest(
        @NotBlank String name,
        @NotBlank String base) {
}
