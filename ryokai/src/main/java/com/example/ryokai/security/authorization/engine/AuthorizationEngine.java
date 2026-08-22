package com.example.ryokai.security.authorization.engine;

import com.example.ryokai.security.authorization.AuthorizationRequest;
import com.example.ryokai.security.authorization.AuthorizationDecision;

/**
 * The unified entry point for all authorization decisions in the system.
 * Orchestrates Membership, Ownership, RBAC, and Business Policies.
 */
public interface AuthorizationEngine {
    AuthorizationDecision authorize(AuthorizationRequest request);
}
