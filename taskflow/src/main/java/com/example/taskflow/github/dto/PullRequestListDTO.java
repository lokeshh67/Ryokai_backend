package com.example.taskflow.github.dto;

import java.util.List;

public record PullRequestListDTO(String repoFullName, List<PullRequestDTO> pullRequests) {}
