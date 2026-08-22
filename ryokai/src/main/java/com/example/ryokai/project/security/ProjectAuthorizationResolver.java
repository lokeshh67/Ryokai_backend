package com.example.ryokai.project.security;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import com.example.ryokai.security.AuthorizationResourceResolver;
import com.example.ryokai.security.PermissionCode;
import com.example.ryokai.security.ScopeType;
import com.example.ryokai.security.WorkspaceType;
import com.example.ryokai.security.authorization.AuthorizationRequest;
import com.example.ryokai.security.authorization.AuthorizationRequestBuilder;
import com.example.ryokai.security.authorization.OwnershipRole;
import com.example.ryokai.security.authorization.WorkspaceTypeResolver;
import com.example.ryokai.project.domain.Project;
import com.example.ryokai.project.infrastructure.persistence.ProjectRepository;
import com.example.ryokai.team.infrastructure.persistence.TeamMemberRepository;
import com.example.ryokai.user.domain.User;

import java.io.Serializable;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

@Component
public class ProjectAuthorizationResolver implements AuthorizationResourceResolver {

    private final ProjectRepository projectRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final AuthorizationRequestBuilder requestBuilder;

    public ProjectAuthorizationResolver(ProjectRepository projectRepository,
                                        TeamMemberRepository teamMemberRepository,
                                        AuthorizationRequestBuilder requestBuilder) {
        this.projectRepository = projectRepository;
        this.teamMemberRepository = teamMemberRepository;
        this.requestBuilder = requestBuilder;
    }

    @Override
    public boolean supportsResourceType(String resourceType) {
        return "Project".equalsIgnoreCase(resourceType);
    }

    @Override
    public boolean supportsClass(Class<?> targetClass) {
        return Project.class.isAssignableFrom(targetClass) || requestBuilder.supportsDto(targetClass, "PROJECT");
    }

    @Override
    public AuthorizationRequest buildRequest(Authentication auth, User user, Object targetDomainObject, PermissionCode permissionCode) {
        if (targetDomainObject instanceof Project project) {
            WorkspaceType type = WorkspaceTypeResolver.fromDomainObject(project);
            Map<String, Long> context = new HashMap<>();
            context.put("organizationId", project.getOrganization() != null ? project.getOrganization().getId() : null);
            context.put("projectId", project.getId());
            context.put("crewId", project.getCrew() != null ? project.getCrew().getId() : null);
    
            Set<OwnershipRole> ownership = EnumSet.noneOf(OwnershipRole.class);
            if (project.getCreatedBy() != null && project.getCreatedBy().getId().equals(user.getId())) {
                ownership.add(OwnershipRole.CREATOR);
                ownership.add(OwnershipRole.PROJECT_OWNER);
            }
            if (project.getTeam() != null && teamMemberRepository.existsByIdTeamIdAndIdUserId(project.getTeam().getId(), user.getId())) {
                ownership.add(OwnershipRole.TEAM_MEMBER);
            }
    
            return requestBuilder.build(
                    user,
                    permissionCode,
                    "PROJECT",
                    project.getId(),
                    type,
                    ScopeType.PROJECT,
                    context,
                    ownership
            );
        } else if (requestBuilder.supportsDto(targetDomainObject.getClass(), "PROJECT")) {
            return requestBuilder.buildFromDto(user, permissionCode, targetDomainObject, "PROJECT");
        }
        return null;
    }

    @Override
    public AuthorizationRequest buildRequest(Authentication auth, User user, Serializable targetId, PermissionCode permissionCode) {
        if (!(targetId instanceof Long projectId)) return null;
        Project project = projectRepository.findById(projectId).orElse(null);
        if (project == null) return null;
        return buildRequest(auth, user, project, permissionCode);
    }
}
