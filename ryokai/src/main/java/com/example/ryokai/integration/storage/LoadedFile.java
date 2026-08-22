package com.example.ryokai.integration.storage;

public record LoadedFile(
    String key,
    String filename,
    String contentType,
    byte[] bytes
) {}
