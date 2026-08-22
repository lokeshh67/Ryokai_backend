package com.example.ryokai.github.dto;

public record PullRequestDTO(
        int number,
        String title,
        String state,
        boolean draft,
        String authorLogin,
        String htmlUrl,
        String headSha,
        String baseBranch,
        Integer additions,
        Integer deletions,
        Integer changedFiles,
        String createdAt,
        String updatedAt,
        String mergedAt) {}
