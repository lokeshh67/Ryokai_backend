package com.example.ryokai.security.authorization.engine;

import com.example.ryokai.security.authorization.AuthorizationRequest;
import com.example.ryokai.security.authorization.AuthorizationDecision;

/**
 * Stage 4: Enforces strict business invariants (e.g., self-approval prevention, minimum reviewer counts).
 */
public interface PolicyEvaluator {
    AuthorizationDecision evaluatePolicies(AuthorizationRequest request);
}
