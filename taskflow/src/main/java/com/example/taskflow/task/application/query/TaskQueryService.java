package com.example.taskflow.task.application.query;

import com.example.taskflow.project.domain.Project;
import com.example.taskflow.task.domain.model.Task;
import com.example.taskflow.user.domain.User;
import com.example.taskflow.task.api.response.TaskResponseDTO;
import com.example.taskflow.task.mapper.TaskResponseMapper;
import com.example.taskflow.crew.infrastructure.persistence.CrewMemberRepository;
import com.example.taskflow.organization.membership.infrastructure.persistence.OrganizationMembershipRepository;
import com.example.taskflow.project.infrastructure.persistence.ProjectRepository;
import com.example.taskflow.task.infrastructure.persistence.TaskRepository;
import com.example.taskflow.team.infrastructure.persistence.TeamMemberRepository;
import com.example.taskflow.task.application.strategy.TaskStrategyFactory;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;
import com.example.taskflow.security.authorization.engine.AuthorizationEngine;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TaskQueryService {

    private final TaskRepository taskRepository;
    private final ProjectRepository projectRepository;
    private final OrganizationMembershipRepository membershipRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final CrewMemberRepository crewMemberRepository;
    private final TaskResponseMapper taskResponseMapper;
    private final AuthorizationEngine authorizationEngine;
    private final TaskStrategyFactory taskStrategyFactory;

    /** Upper bound for raw dashboard/mission-control fetches. */
    private static final int RAW_QUERY_LIMIT = 50;

    /**
     * Raw entity fetch for dashboard-style consumers (Mission Control,
     * ExecutionEngine). Applies the same strict workspace isolation as
     * {@link #getTasksForUser}: the caller only ever receives tasks from
     * workspaces they belong to. Bounded to {@value #RAW_QUERY_LIMIT} items —
     * dashboard consumers only render the top handful and derive a queue.
     */
    public java.util.List<Task> getRawTasksForUser(com.example.taskflow.user.domain.User user, String scope, Long projectId, Long crewId) {
        return getRawTasksForUser(user, projectId, crewId, null);
    }

    public java.util.List<Task> getRawTasksForUser(com.example.taskflow.user.domain.User user, Long projectId, Long crewId, Long orgId) {
        Pageable bounded = PageRequest.of(0, RAW_QUERY_LIMIT);

        if (crewId != null) {
            boolean isMember = crewMemberRepository.existsByIdCrewIdAndIdUserId(crewId, user.getId());
            if (!isMember && !user.isSuperAdmin()) {
                throw new com.example.taskflow.shared.exception.UnauthorizedActionException("You are not authorized to view tasks for this crew.");
            }
            return taskRepository.findByCrewIdWithBridge(crewId, bounded).getContent();
        }

        if (orgId != null) {
            boolean isMember = membershipRepository.existsByUserIdAndOrganizationId(user.getId(), orgId);
            if (!isMember && !user.isSuperAdmin()) {
                throw new com.example.taskflow.shared.exception.UnauthorizedActionException("You are not authorized to view tasks for this organization.");
            }
            return taskRepository.findByOrgIdStrict(orgId, bounded).getContent();
        }

        // Personal workspace (default): only the user's own personal tasks.
        return taskRepository.findPersonalTasksStrict(user, bounded).getContent();
    }

    public Page<TaskResponseDTO> getTasksForUser(User user, Pageable pageable) {
        return getTasksForUser(user, pageable, null, null, null, null, null);
    }

    public Page<TaskResponseDTO> getTasksForUser(User user, Pageable pageable, String scope) {
        return getTasksForUser(user, pageable, scope, null, null, null, null);
    }

    public Page<TaskResponseDTO> getTasksForUser(User user, Pageable pageable, String scope, Long projectId) {
        return getTasksForUser(user, pageable, scope, projectId, null, null, null);
    }

    public Page<TaskResponseDTO> getTasksForUser(User user, Pageable pageable, String scope, Long projectId, Long crewId) {
        return getTasksForUser(user, pageable, scope, projectId, crewId, null, null);
    }

    public Page<TaskResponseDTO> getTasksForUser(User user, Pageable pageable, String scope, Long projectId, Long crewId, Long orgId) {
        return getTasksForUser(user, pageable, scope, projectId, crewId, orgId, null);
    }

    /**
     * STRICT workspace isolation — one dimension per call, exactly like Projects:
     *   crewId   -> only tasks of that crew + tasks of its shared/owned projects (membership required)
     *   projectId -> only tasks of that project (access required)
     *   teamId   -> only tasks of that team + tasks of its projects (membership required)
     *   orgId    -> ONLY tasks of that organization (membership required) — no
     *              personal/crew/created-by mixing ever
     *   none     -> ONLY the user's own personal tasks
     * A user can never see tasks from a workspace they are not in, and org views
     * never leak personal or other-org data.
     */
    public Page<TaskResponseDTO> getTasksForUser(User user, Pageable pageable, String scope, Long projectId, Long crewId, Long orgId, Long teamId) {
        // Project workspace FIRST — the most specific scope. A project board
        // shows ONLY that project's tasks (mode-filtered below); workspace
        // scopes (crew/org/team) never leak into it, even when both params arrive.
        if (projectId != null) {
            Project project = projectRepository.findById(projectId)
                    .orElseThrow(() -> new IllegalArgumentException("Project not found with id: " + projectId));

            boolean isCreator = project.getCreatedBy() != null && project.getCreatedBy().getId().equals(user.getId());
            boolean inOrg = project.getOrganization() != null &&
                    membershipRepository.existsByUserAndOrganization(user, project.getOrganization());
            boolean inTeam = project.getTeam() != null &&
                    teamMemberRepository.existsByIdTeamIdAndIdUserId(project.getTeam().getId(), user.getId());
            // Crew workspace: EVERY crew member can VIEW the project board (act
            // access is collaborator-gated separately on the write side).
            boolean inCrew = project.getCrew() != null &&
                    crewMemberRepository.existsByIdCrewIdAndIdUserId(project.getCrew().getId(), user.getId());
            boolean inSharedCrew = project.getSharedCrews() != null && project.getSharedCrews().stream()
                    .anyMatch(c -> crewMemberRepository.existsByIdCrewIdAndIdUserId(c.getId(), user.getId()));
            boolean isCollaborator = project.getCollaborators() != null && project.getCollaborators().stream()
                    .anyMatch(c -> c.getId().equals(user.getId()));

            if (!isCreator && !inOrg && !inTeam && !inCrew && !inSharedCrew && !isCollaborator && !user.isSuperAdmin()) {
                throw new com.example.taskflow.shared.exception.UnauthorizedActionException("You are not authorized to view tasks for this project.");
            }

            // Mode-pure board (F-011): the mode filter now runs inside the database
            // (see TaskRepository.find{Crew,Org,Personal}TasksByProjectId), so page
            // totals are correct and pages are never short. A crew-scoped project
            // (own crew OR shared into a crew) shows ONLY crew tasks of THIS project;
            // org / personal projects likewise show only their own mode's tasks.
            boolean crewScoped = project.getCrew() != null
                    || (project.getSharedCrews() != null && !project.getSharedCrews().isEmpty());
            Page<Task> projectTasks = crewScoped
                    ? taskRepository.findCrewTasksByProjectId(projectId, pageable)
                    : project.getOrganization() != null
                        ? taskRepository.findOrgTasksByProjectId(projectId, pageable)
                        : taskRepository.findPersonalTasksByProjectId(projectId, pageable);
            return batchMapTasks(projectTasks);
        }

        // Crew workspace: strict (direct crew tasks + tasks of shared/owned projects)
        if (crewId != null) {
            boolean isMember = crewMemberRepository.existsByIdCrewIdAndIdUserId(crewId, user.getId());
            if (!isMember && !user.isSuperAdmin()) {
                throw new com.example.taskflow.shared.exception.UnauthorizedActionException("You are not authorized to view tasks for this crew.");
            }
            return batchMapTasks(taskRepository.findByCrewIdWithBridge(crewId, pageable));
        }

        // Team workspace: strict (direct team tasks + tasks of the team's projects)
        if (teamId != null) {
            boolean isMember = teamMemberRepository.existsByIdTeamIdAndIdUserId(teamId, user.getId());
            if (!isMember && !user.isSuperAdmin()) {
                throw new com.example.taskflow.shared.exception.UnauthorizedActionException("You are not authorized to view tasks for this team.");
            }
            return batchMapTasks(taskRepository.findByTeamIdWithProjectBridge(teamId, pageable));
        }

        // Org workspace: STRICT — only this org's tasks, nothing else
        if (orgId != null) {
            boolean isMember = membershipRepository.existsByUserIdAndOrganizationId(user.getId(), orgId);
            if (!isMember && !user.isSuperAdmin()) {
                throw new com.example.taskflow.shared.exception.UnauthorizedActionException("You are not authorized to view tasks for this organization.");
            }
            return batchMapTasks(taskRepository.findByOrgIdStrict(orgId, pageable));
        }

        // Personal workspace (default): STRICT — only own personal tasks.
        // Scope filter is pushed into the query (F-011) so page totals stay
        // correct. Semantics match the former entityScopeFilter exactly:
        //   me            -> personal tasks assigned to the caller
        //   org/organization -> empty (personal tasks are never org-scoped)
        //   crews/crew    -> personal tasks linked to a crew/shared-crew project
        //   everything else (created_by_me, PERSONAL, null) -> all own personal tasks
        if ("me".equalsIgnoreCase(scope)) {
            return batchMapTasks(taskRepository.findPersonalTasksByAssignee(user, pageable));
        }
        if ("org".equalsIgnoreCase(scope) || "organization".equalsIgnoreCase(scope)) {
            return new PageImpl<>(List.of(), pageable, 0);
        }
        if ("crews".equalsIgnoreCase(scope) || "crew".equalsIgnoreCase(scope)) {
            return batchMapTasks(taskRepository.findPersonalTasksCrewLinked(user, pageable));
        }
        return batchMapTasks(taskRepository.findPersonalTasksStrict(user, pageable));
    }

    public TaskResponseDTO getTaskForUser(Long taskId, User user) {
        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new IllegalArgumentException("Task not found with id: " + taskId));

        // Defense-in-depth: the controller's @PreAuthorize TASK_VIEW check is the
        // primary gate; the per-mode strategy re-verifies visibility here so this
        // method is safe for any future caller too. Super admins bypass, matching
        // the list-path isolation rules above.
        if (user == null || (!user.isSuperAdmin() && !taskStrategyFactory.get(task).canView(user, task))) {
            throw new com.example.taskflow.shared.exception.UnauthorizedActionException("You are not authorized to view this task.");
        }

        return taskResponseMapper.mapToTaskResponseDTO(task);
    }

    private Page<TaskResponseDTO> batchMapTasks(Page<Task> page) {
        if (page.isEmpty()) return new PageImpl<>(List.of(), page.getPageable(), page.getTotalElements());
        List<TaskResponseDTO> dtos = page.stream()
                .map(taskResponseMapper::mapToTaskResponseDTO)
                .collect(Collectors.toList());
        return new PageImpl<>(dtos, page.getPageable(), page.getTotalElements());
    }
}