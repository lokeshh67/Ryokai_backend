package com.example.ryokai.task.api.response;

public record ImageUploadResponseDTO(
    String imageKey,
    String originalFilename,
    String uploadStatus
) {}
