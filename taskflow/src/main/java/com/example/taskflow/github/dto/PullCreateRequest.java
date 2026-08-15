package com.example.taskflow.github.dto;

import jakarta.validation.constraints.NotBlank;

/** Open a pull request from head into base. */
public record PullCreateRequest(
        @NotBlank String title,
        String body,
        @NotBlank String head,
        @NotBlank String base) {
}
