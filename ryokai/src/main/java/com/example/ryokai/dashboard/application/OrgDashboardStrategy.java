package com.example.ryokai.dashboard.application;

import com.example.ryokai.task.domain.model.TaskStatus;
import com.example.ryokai.user.domain.User;
import com.example.ryokai.dashboard.dto.DashboardStatsDTO;
import com.example.ryokai.task.infrastructure.persistence.TaskRepository;
import com.example.ryokai.security.authorization.engine.AuthorizationEngine;
import com.example.ryokai.security.PermissionCode;
import com.example.ryokai.team.infrastructure.persistence.TeamMemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;

@Component
@RequiredArgsConstructor
public class OrgDashboardStrategy implements DashboardStatsStrategy {

    private final TaskRepository taskRepository;
    private final AuthorizationEngine authorizationEngine;
    private final TeamMemberRepository teamMemberRepository;

    @Override
    public boolean supports(String scope) {
        return "ORG".equalsIgnoreCase(scope) || "ORGANIZATION".equalsIgnoreCase(scope);
    }

    @Override
    public DashboardStatsDTO computeStats(User user, Long orgId, Long crewId) {
        if (orgId == null) {
            throw new IllegalArgumentException("Organization ID is required for organization dashboard view");
        }

        boolean isOrgWide = authorizationEngine.authorize(com.example.ryokai.security.authorization.AuthorizationRequest.builder(user, PermissionCode.DASHBOARD_VIEW).context(java.util.Map.of("organizationId", orgId)).requiredScope(com.example.ryokai.security.ScopeType.ORGANIZATION).build()).isGranted();
        List<Long> teamScopes = null;
        if (!isOrgWide) {
            teamScopes = teamMemberRepository.findByIdUserId(user.getId()).stream()
                    .filter(tm -> tm.getTeam() != null && tm.getTeam().getOrganization() != null && tm.getTeam().getOrganization().getId().equals(orgId))
                    .map(tm -> tm.getTeam().getId())
                    .collect(java.util.stream.Collectors.toList());
        }

        LocalDate now = LocalDate.now();
        Long userId = user.getId();

        if (teamScopes == null) {
            // Org-wide totals
            long totalTasks = taskRepository.countByOrgIdAndArchivedFalse(orgId);
            long todoCount = taskRepository.countByOrgIdAndCurrentStatusAndArchivedFalse(orgId, TaskStatus.IN_PROGRESS);
            long inReviewCount = taskRepository.countByOrgIdAndCurrentStatusAndArchivedFalse(orgId, TaskStatus.SUBMITTED);
            long doneCount = taskRepository.countByOrgIdAndCurrentStatusInAndArchivedFalse(orgId, TERMINAL_STATUSES);
            long revisionsCount = taskRepository.countByOrgIdAndCurrentStatusAndArchivedFalse(orgId, TaskStatus.REJECTED);
            long overdueCount = taskRepository.countByOrgIdOverdue(orgId, now, TERMINAL_STATUSES);
            long assignedToMeCount = taskRepository.countByOrgIdAndUser(orgId, userId);

            return createDto(totalTasks, todoCount, inReviewCount, doneCount, revisionsCount, overdueCount, assignedToMeCount);
        } else if (!teamScopes.isEmpty()) {
            // Team-scoped totals
            long totalTasks = taskRepository.countByOrgIdAndTeamIdIn(orgId, teamScopes);
            long todoCount = taskRepository.countByOrgIdAndTeamIdInByStatus(orgId, teamScopes, TaskStatus.IN_PROGRESS);
            long inReviewCount = taskRepository.countByOrgIdAndTeamIdInByStatus(orgId, teamScopes, TaskStatus.SUBMITTED);
            long doneCount = taskRepository.countByOrgIdAndTeamIdInByStatusIn(orgId, teamScopes, TERMINAL_STATUSES);
            long revisionsCount = taskRepository.countByOrgIdAndTeamIdInByStatus(orgId, teamScopes, TaskStatus.REJECTED);
            long overdueCount = taskRepository.countByOrgIdAndTeamIdInOverdue(orgId, teamScopes, now, TERMINAL_STATUSES);
            long assignedToMeCount = taskRepository.countByOrgIdAndUser(orgId, userId);

            return createDto(totalTasks, todoCount, inReviewCount, doneCount, revisionsCount, overdueCount, assignedToMeCount);
        } else {
            // Option B fallback: org member without any team
            long totalTasks = taskRepository.countByOrgIdAndUser(orgId, userId);
            long todoCount = taskRepository.countByOrgIdAndUserByStatus(orgId, userId, TaskStatus.IN_PROGRESS);
            long inReviewCount = taskRepository.countByOrgIdAndUserByStatus(orgId, userId, TaskStatus.SUBMITTED);
            long doneCount = taskRepository.countByOrgIdAndUserByStatusIn(orgId, userId, TERMINAL_STATUSES);
            long revisionsCount = taskRepository.countByOrgIdAndUserByStatus(orgId, userId, TaskStatus.REJECTED);
            long overdueCount = taskRepository.countByOrgIdAndUserOverdue(orgId, userId, now, TERMINAL_STATUSES);
            long assignedToMeCount = totalTasks;

            return createDto(totalTasks, todoCount, inReviewCount, doneCount, revisionsCount, overdueCount, assignedToMeCount);
        }
    }
}