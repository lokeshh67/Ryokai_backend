package com.example.taskflow.github.application;

/** Raised for any GitHub App flow failure (bad signature, token issues, API errors).
 * Carries the upstream HTTP status when known (401 = revoked/expired credential) and
 * an optional machine-readable error code the frontend reacts to. */
public class GithubException extends RuntimeException {

    private final int status;
    private final String errorCode;

    public GithubException(String message) {
        this(message, -1, null);
    }

    public GithubException(String message, Throwable cause) {
        super(message, cause);
        this.status = -1;
        this.errorCode = null;
    }

    public GithubException(String message, int status) {
        this(message, status, null);
    }

    public GithubException(String message, int status, String errorCode) {
        super(message);
        this.status = status;
        this.errorCode = errorCode;
    }

    public int getStatus() {
        return status;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
