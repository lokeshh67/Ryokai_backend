package com.example.taskflow.security.authorization.engine.impl;

import com.example.taskflow.security.authorization.AuthorizationDecision;
import com.example.taskflow.security.authorization.AuthorizationRequest;
import com.example.taskflow.security.authorization.OwnershipRole;
import com.example.taskflow.security.authorization.engine.OwnershipResolver;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.Set;

@Component
public class OwnershipResolverImpl implements OwnershipResolver {

    @Override
    public AuthorizationDecision resolveOwnership(AuthorizationRequest request) {
        if (request.getUser() == null || request.getUser().getId() == null) {
            return AuthorizationDecision.deny("OWNERSHIP", "Anonymous access is not allowed");
        }

        Long orgId = extractOrganizationId(request);

        if (request.getUser().isSuperAdmin() && orgId == null) {
            // AC-7: a platform super admin must NOT access org-scoped (tenant) data
            // without an actual org membership. The bypass therefore applies only to
            // non-org scopes (platform/personal/crew), signalled by the absence of
            // organizationId in the request context. Org-scoped requests fall through
            // to the standard ownership evaluation below, so a super admin needs a
            // real org membership to act inside a tenant.
            return AuthorizationDecision.allow("OWNERSHIP", "SuperAdmin bypass (non-org scope)");
        }

        Set<OwnershipRole> userAssignments = request.getOwnership();
        if (userAssignments == null || userAssignments.isEmpty()) {
            return AuthorizationDecision.abstain("User has no intrinsic assignments on this resource");
        }

        Set<OwnershipRole> requiredAssignments = OwnershipActionRegistry.getRequiredAssignments(request.getAction());
        if (requiredAssignments.isEmpty()) {
            return AuthorizationDecision.abstain("Action is not inherently granted by intrinsic ownership (requires RBAC)");
        }

        boolean hasOverlap = !Collections.disjoint(userAssignments, requiredAssignments);

        if (hasOverlap) {
            return AuthorizationDecision.allow("OWNERSHIP", "User holds required intrinsic assignment for personal workflow");
        }

        return AuthorizationDecision.abstain("User lacks required intrinsic assignment for this specific action");
    }

    private Long extractOrganizationId(AuthorizationRequest request) {
        Object idObj = request.getContext().get("organizationId");
        if (idObj instanceof Number number) {
            return org.springframework.util.NumberUtils.convertNumberToTargetClass(number, Long.class);
        }
        return null;
    }
}
