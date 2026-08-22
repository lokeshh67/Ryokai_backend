package com.example.ryokai.security.authorization.engine;

import com.example.ryokai.security.authorization.AuthorizationRequest;
import com.example.ryokai.security.authorization.AuthorizationDecision;

/**
 * Stage 3: Evaluates explicit permissions, scopes, and assignments for cross-boundary or administrative actions.
 */
public interface RBACAuthorizer {
    AuthorizationDecision authorize(AuthorizationRequest request);
}
