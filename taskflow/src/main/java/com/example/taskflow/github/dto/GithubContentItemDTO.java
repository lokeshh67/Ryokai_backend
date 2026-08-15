package com.example.taskflow.github.dto;

/**
 * One entry in a repository directory listing (read-only Contents API browse).
 * {@code type} is "file" or "dir" - no content payload is fetched, only metadata,
 * so browsing stays cheap.
 */
public record GithubContentItemDTO(String name, String path, String type, long size) {
}
