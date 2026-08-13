package com.example.taskflow.github.dto;

public record CommitDTO(
        String sha,
        String message,
        String authorName,
        String authorLogin,
        String avatarUrl,
        String htmlUrl,
        String branch,
        String committedAt) {}
