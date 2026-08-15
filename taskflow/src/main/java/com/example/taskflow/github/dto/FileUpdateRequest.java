package com.example.taskflow.github.dto;

import jakarta.validation.constraints.NotBlank;

/** Create or update a file via the Contents write API. sha is required for updates. */
public record FileUpdateRequest(
        @NotBlank String path,
        @NotBlank String message,
        @NotBlank String content,
        @NotBlank String branch,
        String sha) {
}
