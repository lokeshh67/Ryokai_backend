package com.example.taskflow.github.dto;

import java.util.List;

/**
 * Repositories visible to the current user. {@code connected} tells the frontend
 * whether this Ryokai user has authorized a GitHub account at all — an empty list
 * with {@code connected=false} means "connect your GitHub account", not "no repos".
 */
public record RepoListDTO(boolean connected, List<RepoDTO> repositories) {

    public static RepoListDTO notConnected() {
        return new RepoListDTO(false, List.of());
    }
}
