package com.example.taskflow.github.dto;

import java.util.List;

public record CommitListDTO(String repoFullName, List<CommitDTO> commits) {}
