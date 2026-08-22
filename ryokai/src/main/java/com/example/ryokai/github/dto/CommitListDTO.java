package com.example.ryokai.github.dto;

import java.util.List;

public record CommitListDTO(String repoFullName, List<CommitDTO> commits) {}
