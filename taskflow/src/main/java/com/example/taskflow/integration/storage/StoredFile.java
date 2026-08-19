package com.example.taskflow.integration.storage;

public record StoredFile(
    String key,
    String url,
    String originalFilename,
    long sizeBytes
) {}
