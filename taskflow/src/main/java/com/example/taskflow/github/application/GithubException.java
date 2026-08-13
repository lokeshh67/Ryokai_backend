package com.example.taskflow.github.application;

/** Raised for any GitHub App flow failure (bad signature, token issues, API errors).
 * Carries the upstream HTTP status when known (401 = revoked/expired credential). */
public class GithubException extends RuntimeException {

    private final int status;

    public GithubException(String message) {
        this(message, -1);
    }

    public GithubException(String message, Throwable cause) {
        super(message, cause);
        this.status = -1;
    }

    public GithubException(String message, int status) {
        super(message);
        this.status = status;
    }

    public int getStatus() {
        return status;
    }
}
