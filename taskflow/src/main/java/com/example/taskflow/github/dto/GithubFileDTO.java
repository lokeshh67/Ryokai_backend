package com.example.taskflow.github.dto;

/** A single repository file: metadata + sha (for edits) + decoded UTF-8 content. */
public record GithubFileDTO(
        String name,
        String path,
        long size,
        String sha,
        String content,
        String encoding,
        String branch) {
}
