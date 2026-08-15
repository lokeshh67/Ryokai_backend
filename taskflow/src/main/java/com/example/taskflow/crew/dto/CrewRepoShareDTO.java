package com.example.taskflow.crew.dto;

import java.time.LocalDateTime;

/** A repo a crew member shared into a crew project, with its owner. */
public record CrewRepoShareDTO(
        Long crewId,
        Long projectId,
        String repoFullName,
        Long ownerUserId,
        String ownerGithubLogin,
        LocalDateTime sharedAt) {
}
