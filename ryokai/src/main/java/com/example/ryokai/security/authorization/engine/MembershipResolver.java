package com.example.ryokai.security.authorization.engine;

import com.example.ryokai.security.authorization.AuthorizationRequest;
import com.example.ryokai.security.authorization.AuthorizationDecision;

/**
 * Stage 1: Determines if the user has baseline visibility into the requested workspace.
 */
public interface MembershipResolver {
    AuthorizationDecision resolveMembership(AuthorizationRequest request);
}
