package com.example.ryokai.integration.storage;

public record StoredFile(
    String key,
    String url,
    String originalFilename,
    long sizeBytes
) {}
