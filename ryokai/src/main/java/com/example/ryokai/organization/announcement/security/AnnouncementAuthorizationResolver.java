package com.example.ryokai.organization.announcement.security;

import com.example.ryokai.organization.announcement.domain.Announcement;
import com.example.ryokai.organization.announcement.infrastructure.persistence.AnnouncementRepository;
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
public class AnnouncementAuthorizationResolver implements AuthorizationResourceResolver {

    private final AnnouncementRepository announcementRepository;
    private final AuthorizationRequestBuilder requestBuilder;

    @Override
    public boolean supportsClass(Class<?> targetClass) {
        return Announcement.class.isAssignableFrom(targetClass) || requestBuilder.supportsDto(targetClass, "ANNOUNCEMENT");
    }

    @Override
    public boolean supportsResourceType(String resourceType) {
        return "Announcement".equalsIgnoreCase(resourceType);
    }

    @Override
    public AuthorizationRequest buildRequest(Authentication auth, User user, Object targetDomainObject, PermissionCode permission) {
        if (targetDomainObject instanceof Announcement announcement) {
            java.util.Map<String, Long> context = new java.util.HashMap<>();
            if (announcement.getOrganization() != null) {
                context.put("organizationId", announcement.getOrganization().getId());
            }
            java.util.Set<com.example.ryokai.security.authorization.OwnershipRole> ownership = java.util.EnumSet.noneOf(com.example.ryokai.security.authorization.OwnershipRole.class);
            if (announcement.getAuthor() != null && announcement.getAuthor().getId().equals(user.getId())) {
                ownership.add(com.example.ryokai.security.authorization.OwnershipRole.CREATOR);
            }
            com.example.ryokai.security.ScopeType scope = com.example.ryokai.security.ScopeType.valueOf(com.example.ryokai.security.PermissionMetadataRegistry.getRecommendedScope(permission.name()));
            
            return requestBuilder.build(user, permission, "Announcement", announcement.getId(), com.example.ryokai.security.WorkspaceType.ORGANIZATION, scope, context, ownership);
        }
        
        return requestBuilder.buildFromDto(user, permission, targetDomainObject, "ANNOUNCEMENT");
    }

    @Override
    public AuthorizationRequest buildRequest(Authentication auth, User user, Serializable targetId, PermissionCode permission) {
        if (targetId instanceof Long id) {
            Announcement announcement = announcementRepository.findById(id).orElse(null);
            if (announcement != null) {
                return buildRequest(auth, user, announcement, permission);
            }
        }
        return null;
    }
}
