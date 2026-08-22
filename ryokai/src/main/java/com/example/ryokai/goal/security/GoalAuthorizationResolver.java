package com.example.ryokai.goal.security;

import com.example.ryokai.goal.domain.Goal;
import com.example.ryokai.goal.infrastructure.persistence.GoalRepository;
import com.example.ryokai.security.AuthorizationResourceResolver;
import com.example.ryokai.security.PermissionCode;
import com.example.ryokai.security.authorization.AuthorizationRequest;
import com.example.ryokai.security.authorization.AuthorizationRequestBuilder;
import com.example.ryokai.user.domain.User;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import java.io.Serializable;

@Component
@RequiredArgsConstructor
public class GoalAuthorizationResolver implements AuthorizationResourceResolver {

    private final GoalRepository goalRepository;
    private final AuthorizationRequestBuilder requestBuilder;

    @Override
    public boolean supportsClass(Class<?> targetClass) {
        return Goal.class.isAssignableFrom(targetClass) || requestBuilder.supportsDto(targetClass, "GOAL");
    }

    @Override
    public boolean supportsResourceType(String resourceType) {
        return "Goal".equalsIgnoreCase(resourceType);
    }

    @Override
    public AuthorizationRequest buildRequest(Authentication auth, User user, Object targetDomainObject, PermissionCode permission) {
        if (targetDomainObject instanceof Goal goal) {
            java.util.Map<String, Long> context = new java.util.HashMap<>();
            if (goal.getOrganization() != null) {
                context.put("organizationId", goal.getOrganization().getId());
            }
            java.util.Set<com.example.ryokai.security.authorization.OwnershipRole> ownership = java.util.EnumSet.noneOf(com.example.ryokai.security.authorization.OwnershipRole.class);
            if (goal.getOwner() != null && goal.getOwner().getId().equals(user.getId())) {
                ownership.add(com.example.ryokai.security.authorization.OwnershipRole.CREATOR);
            }
            com.example.ryokai.security.ScopeType scope = com.example.ryokai.security.ScopeType.valueOf(com.example.ryokai.security.PermissionMetadataRegistry.getRecommendedScope(permission.name()));
            
            return requestBuilder.build(user, permission, "Goal", goal.getId(), com.example.ryokai.security.WorkspaceType.ORGANIZATION, scope, context, ownership);
        }
        
        return requestBuilder.buildFromDto(user, permission, targetDomainObject, "GOAL");
    }

    @Override
    public AuthorizationRequest buildRequest(Authentication auth, User user, Serializable targetId, PermissionCode permission) {
        if (targetId instanceof Long id) {
            Goal goal = goalRepository.findById(id).orElse(null);
            if (goal != null) {
                return buildRequest(auth, user, goal, permission);
            }
        }
        return null;
    }
}
