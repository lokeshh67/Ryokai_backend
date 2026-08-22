package com.example.ryokai.github.dto;

import java.util.List;

public record PullRequestListDTO(String repoFullName, List<PullRequestDTO> pullRequests) {}
