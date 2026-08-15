package com.example.taskflow.github.dto;

import java.time.LocalDateTime;

/** A task's linked pull request with live mirror metadata (title/state/etc.). */
public record TaskPullLinkDTO(
        String repoFullName,
        Integer prNumber,
        String title,
        String state,
        String htmlUrl,
        String authorLogin,
        Integer additions,
        Integer deletions,
        LocalDateTime linkedAt) {
}
