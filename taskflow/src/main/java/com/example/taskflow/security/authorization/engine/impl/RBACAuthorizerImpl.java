package com.example.taskflow.security.authorization.engine.impl;

import com.example.taskflow.organization.membership.domain.OrganizationMembership;
import com.example.taskflow.organization.membership.infrastructure.persistence.OrganizationMembershipRepository;
import com.example.taskflow.organization.rbac.domain.RolePermissionScope;
import com.example.taskflow.organization.rbac.domain.UserPermissionOverride;
import com.example.taskflow.organization.rbac.infrastructure.persistence.RolePermissionScopeRepository;
import com.example.taskflow.organization.rbac.infrastructure.persistence.ResourceAssignmentRepository;
import com.example.taskflow.organization.rbac.infrastructure.persistence.UserPermissionOverrideRepository;
import com.example.taskflow.organization.rbac.domain.ResourceAssignment;
import com.example.taskflow.project.infrastructure.persistence.ProjectRepository;
import com.example.taskflow.security.PermissionCode;
import com.example.taskflow.security.PermissionImplications;
import com.example.taskflow.security.ScopeType;
import com.example.taskflow.security.authorization.AuthorizationDecision;
import com.example.taskflow.security.authorization.AuthorizationRequest;

import com.example.taskflow.security.authorization.engine.RBACAuthorizer;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class RBACAuthorizerImpl implements RBACAuthorizer {

    private final OrganizationMembershipRepository membershipRepository;
    private final UserPermissionOverrideRepository overrideRepository;
    private final RolePermissionScopeRepository rpsRepository;
    private final ResourceAssignmentRepository resourceAssignmentRepository;
    private final ProjectRepository projectRepository;

    public RBACAuthorizerImpl(OrganizationMembershipRepository membershipRepository,
                              UserPermissionOverrideRepository overrideRepository,
                              RolePermissionScopeRepository rpsRepository,
                              ResourceAssignmentRepository resourceAssignmentRepository,
                              ProjectRepository projectRepository) {
        this.membershipRepository = membershipRepository;
        this.overrideRepository = overrideRepository;
        this.rpsRepository = rpsRepository;
        this.resourceAssignmentRepository = resourceAssignmentRepository;
        this.projectRepository = projectRepository;
    }

    @Override
    public AuthorizationDecision authorize(AuthorizationRequest request) {
        if (request.getUser() == null || request.getUser().getId() == null) {
            return AuthorizationDecision.deny("RBAC", "User must be authenticated for RBAC check");
        }

        Long orgId = extractOrganizationId(request);

        if (request.getUser().isSuperAdmin() && orgId == null) {
            // AC-7: a platform super admin must NOT access org-scoped (tenant) data
            // without an actual org membership. The bypass therefore applies only to
            // non-org scopes (platform/personal/crew), signalled by the absence of
            // organizationId in the request context. Org-scoped requests fall through
            // to the standard membership + role/scope evaluation below, so a super
            // admin needs a real org membership (and role grant) to act inside a tenant.
            // Platform-scoped endpoints (/api/v1/platform/**) are gated separately by
            // SecurityConfig hasRole("SUPER_ADMIN") + PlatformAuthorizationService.
            return AuthorizationDecision.allow("RBAC", "SuperAdmin bypass (non-org scope)");
        }

        if (orgId == null) {
            return AuthorizationDecision.abstain("Not an organization workspace request");
        }

        OrganizationMembership membership = membershipRepository.findByUserIdAndOrganizationId(request.getUser().getId(), orgId)
                .orElse(null);

        if (membership == null) {
            return AuthorizationDecision.deny("RBAC", "User is not a member of the organization");
        }

        if (membership.getOrgRole() == null) {
            return AuthorizationDecision.deny("RBAC", "User has no role in the organization");
        }

        List<Long> roleIds = new ArrayList<>();
        roleIds.add(membership.getOrgRole().getId());

        // Check overrides
        List<UserPermissionOverride> overrides = overrideRepository.findActiveByUserAndOrg(
                request.getUser().getId(), orgId, LocalDateTime.now());

        for (UserPermissionOverride override : overrides) {
            if (override.getPermission().getCode().equals(request.getAction().code())) {
                if ("DENY".equals(override.getOverrideType())) {
                    return AuthorizationDecision.deny("RBAC", "Explicitly denied by user override");
                }
                if ("GRANT".equals(override.getOverrideType())) {
                    return AuthorizationDecision.allow("RBAC", "Explicitly granted by user override");
                }
            }
        }

        // Expand requested permission to include implied permissions
        Set<PermissionCode> satisfyingPermissions = findSatisfyingPermissions(request.getAction());
        Set<String> satisfyingCodes = satisfyingPermissions.stream().map(PermissionCode::code).collect(Collectors.toSet());

        List<RolePermissionScope> grants = rpsRepository.findByRoleIdIn(roleIds).stream()
                .filter(rps -> rps.getPermission() != null && satisfyingCodes.contains(rps.getPermission().getCode()))
                .collect(Collectors.toList());

        if (grants.isEmpty()) {
            return AuthorizationDecision.deny("RBAC", "User roles do not grant required permission");
        }

        // Resolve generic resource assignments if the role defines any limitations
        // For this phase, if we have a valid grant, we grant access.
        // Generic Resource Assignment limits what a user can do inside their scope.
        return evaluateScopeAndAssignment(request, grants);
    }

    private AuthorizationDecision evaluateScopeAndAssignment(AuthorizationRequest request, List<RolePermissionScope> grants) {
        ScopeType requiredScope = request.getRequiredScope(); // from request
        boolean requiresAssignment = com.example.taskflow.security.PermissionMetadataRegistry.requiresResourceAssignment(request.getAction().code());

        for (RolePermissionScope grant : grants) {
            ScopeType grantedScope = ScopeType.valueOf(grant.getScope().getCode());
            if (grantedScope.includes(requiredScope)) {
                
                if (!requiresAssignment || grantedScope == ScopeType.ORGANIZATION) {
                    return AuthorizationDecision.allow("RBAC", "RBAC Role grants required global permission and scope");
                }
                
                List<com.example.taskflow.organization.rbac.domain.ResourceAssignment> assignments = resourceAssignmentRepository.findByRolePermissionScopeId(grant.getId());
                
                if (assignments.isEmpty()) {
                    continue; // This grant requires resource assignment but none exist; check next grant.
                }

                for (com.example.taskflow.organization.rbac.domain.ResourceAssignment ra : assignments) {
                    if (assignmentMatches(request, requiredScope, ra)) {
                        return AuthorizationDecision.allow("RBAC", "RBAC Role grants permission and matching resource assignment");
                    }
                }
                
                // No assignment matched, continue checking other grants.
            }
        }

        return AuthorizationDecision.deny("RBAC", "RBAC Role grants permission but insufficient scope or missing resource assignment");
    }

    private Long extractIdFromContext(AuthorizationRequest request, String key) {
        Object idObj = request.getContext().get(key);
        if (idObj instanceof Number number) {
            return org.springframework.util.NumberUtils.convertNumberToTargetClass(number, Long.class);
        }
        return null;
    }

    /**
     * Resolves whether a resource assignment (e.g. TEAM/1, PROJECT/3) actually covers
     * the resource being accessed. The key hierarchy rule: a TEAM-scoped assignment
     * authorizes every resource that lives inside that team (e.g. viewing a project
     * that belongs to team 1), not just the team itself. Without this, a team-scoped
     * grant could never match a project request and every project in the team was
     * denied with "insufficient scope or missing resource assignment".
     */
    private boolean assignmentMatches(AuthorizationRequest request, ScopeType requiredScope,
                                      ResourceAssignment ra) {
        if (ra.getResourceId() == null) {
            return false;
        }
        String resType = ra.getResourceType() != null ? ra.getResourceType().toUpperCase() : "";

        if ("TEAM".equals(resType)) {
            Long teamId = null;
            if (requiredScope == ScopeType.TEAM) {
                teamId = extractIdFromContext(request, "teamId");
            } else if (requiredScope == ScopeType.PROJECT) {
                Long projectId = extractIdFromContext(request, "projectId");
                teamId = projectId != null ? projectRepository.findTeamIdById(projectId) : null;
            } else {
                return false;
            }
            return teamId != null && teamId.equals(ra.getResourceId());
        }

        if ("PROJECT".equals(resType)) {
            if (requiredScope == ScopeType.PROJECT) {
                Long projectId = extractIdFromContext(request, "projectId");
                return projectId != null && projectId.equals(ra.getResourceId());
            }
            return false;
        }

        // OWN / ORGANIZATION / unknown: match the directly-extracted id.
        Long targetId = null;
        if (requiredScope == ScopeType.OWN) {
            targetId = extractIdFromContext(request, "userId");
        } else if (requiredScope == ScopeType.TEAM) {
            targetId = extractIdFromContext(request, "teamId");
        } else if (requiredScope == ScopeType.PROJECT) {
            targetId = extractIdFromContext(request, "projectId");
        } else if (requiredScope == ScopeType.ORGANIZATION) {
            targetId = extractOrganizationId(request);
        }
        if (targetId == null && request.getResourceId() != null) {
            targetId = request.getResourceId();
        }
        return targetId != null && targetId.equals(ra.getResourceId());
    }

    private Set<PermissionCode> findSatisfyingPermissions(PermissionCode required) {
        EnumSet<PermissionCode> satisfying = EnumSet.of(required);
        for (PermissionCode candidate : PermissionCode.values()) {
            if (candidate != required && PermissionImplications.implies(candidate, required)) {
                satisfying.add(candidate);
            }
        }
        return satisfying;
    }

    private Long extractOrganizationId(AuthorizationRequest request) {
        Object idObj = request.getContext().get("organizationId");
        if (idObj instanceof Number number) {
            return org.springframework.util.NumberUtils.convertNumberToTargetClass(number, Long.class);
        }
        return null;
    }
}
