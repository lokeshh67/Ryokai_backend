package com.example.taskflow.github.dto;

public record RepoDTO(
        String fullName,
        boolean isPrivate,
        String defaultBranch,
        String permissionsJson,
        long openPullRequests,
        long mergedPullRequests) {}
