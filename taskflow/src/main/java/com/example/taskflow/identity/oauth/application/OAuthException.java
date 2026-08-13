package com.example.taskflow.identity.oauth.application;

/** Raised for any OAuth flow failure (invalid state, token exchange error, provider error). */
public class OAuthException extends RuntimeException {

    public OAuthException(String message) {
        super(message);
    }

    public OAuthException(String message, Throwable cause) {
        super(message, cause);
    }
}
