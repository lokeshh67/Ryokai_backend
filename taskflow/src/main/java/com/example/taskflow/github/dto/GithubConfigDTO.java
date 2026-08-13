package com.example.taskflow.github.dto;

public record GithubConfigDTO(boolean appConfigured, String installUrl, boolean connected, String githubLogin) {

    public static GithubConfigDTO unconfigured() {
        return new GithubConfigDTO(false, null, false, null);
    }
}
