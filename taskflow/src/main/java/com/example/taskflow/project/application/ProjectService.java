package com.example.taskflow.project.application;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.taskflow.organization.core.domain.Organization;
import com.example.taskflow.project.domain.Project;
import com.example.taskflow.project.domain.ProjectRepositoryLink;
import com.example.taskflow.project.domain.ProjectScope;
import com.example.taskflow.crew.domain.Crew;
import com.example.taskflow.team.domain.Team;
import com.example.taskflow.user.domain.User;
import com.example.taskflow.project.dto.ProjectRequestDTO;
import com.example.taskflow.project.dto.ProjectResponseDTO;
import com.example.taskflow.organization.core.infrastructure.persistence.OrganizationRepository;
import com.example.taskflow.project.infrastructure.persistence.ProjectRepository;
import com.example.taskflow.project.infrastructure.persistence.ProjectRepositoryLinkRepository;
import com.example.taskflow.github.application.GithubUserAccessService;
import com.example.taskflow.github.infrastructure.persistence.RepositoryConnectionRepository;
import com.example.taskflow.task.infrastructure.persistence.TaskRepository;
import com.example.taskflow.crew.infrastructure.persistence.CrewMemberRepository;
import com.example.taskflow.team.infrastructure.persistence.TeamRepository;
import com.example.taskflow.team.infrastructure.persistence.TeamMemberRepository;
import com.example.taskflow.organization.membership.infrastructure.persistence.OrganizationMembershipRepository;
import com.example.taskflow.security.PermissionCode;
import com.example.taskflow.security.authorization.engine.AuthorizationEngine;

@Service
public class ProjectService {

    private final ProjectRepository projectRepository;
    private final ProjectRepositoryLinkRepository projectRepositoryLinkRepository;
    private final RepositoryConnectionRepository repositoryConnectionRepository;
    private final GithubUserAccessService githubUserAccessService;
    private final TaskRepository taskRepository;
    private final OrganizationRepository organizationRepository;
    private final TeamRepository teamRepository;
    private final OrganizationMembershipRepository membershipRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final CrewMemberRepository crewMemberRepository;
    private final AuthorizationEngine authorizationEngine;
    private final com.example.taskflow.team.infrastructure.persistence.TeamObserverRepository teamObserverRepository;
    private final com.example.taskflow.crew.infrastructure.persistence.CrewRepository crewRepository;
    private final com.example.taskflow.crew.infrastructure.persistence.CrewRepoShareRepository crewShareRepository;
    private final com.example.taskflow.github.infrastructure.persistence.RepoInvitationRepository repoInvitationRepository;
    private final com.example.taskflow.user.infrastructure.persistence.UserRepository userRepository;

    public ProjectService(ProjectRepository projectRepository,
                          ProjectRepositoryLinkRepository projectRepositoryLinkRepository,
                          RepositoryConnectionRepository repositoryConnectionRepository,
                          GithubUserAccessService githubUserAccessService,
                          TaskRepository taskRepository,
                          OrganizationRepository organizationRepository,
                          TeamRepository teamRepository,
                          OrganizationMembershipRepository membershipRepository,
                          TeamMemberRepository teamMemberRepository,
                          CrewMemberRepository crewMemberRepository,
                          AuthorizationEngine authorizationEngine,
                          com.example.taskflow.team.infrastructure.persistence.TeamObserverRepository teamObserverRepository,
                          com.example.taskflow.crew.infrastructure.persistence.CrewRepository crewRepository,
                          com.example.taskflow.crew.infrastructure.persistence.CrewRepoShareRepository crewShareRepository,
                          com.example.taskflow.github.infrastructure.persistence.RepoInvitationRepository repoInvitationRepository,
                          com.example.taskflow.user.infrastructure.persistence.UserRepository userRepository) {
        this.projectRepository = projectRepository;
        this.projectRepositoryLinkRepository = projectRepositoryLinkRepository;
        this.githubUserAccessService = githubUserAccessService;
        this.repositoryConnectionRepository = repositoryConnectionRepository;
        this.taskRepository = taskRepository;
        this.organizationRepository = organizationRepository;
        this.teamRepository = teamRepository;
        this.membershipRepository = membershipRepository;
        this.teamMemberRepository = teamMemberRepository;
        this.crewMemberRepository = crewMemberRepository;
        this.authorizationEngine = authorizationEngine;
        this.teamObserverRepository = teamObserverRepository;
        this.crewRepository = crewRepository;
        this.crewShareRepository = crewShareRepository;
        this.repoInvitationRepository = repoInvitationRepository;
        this.userRepository = userRepository;
    }

    private boolean hasOrgPermission(User user, Organization org, PermissionCode permissionCode) {
        if (user == null || org == null || org.getId() == null) return false;
        if (user.isSuperAdmin()) return true;
        return authorizationEngine.authorize(com.example.taskflow.security.authorization.AuthorizationRequest.builder(user, permissionCode).context(java.util.Map.of("organizationId", org.getId())).requiredScope(com.example.taskflow.security.ScopeType.ORGANIZATION).build()).isGranted();
    }

    @Transactional(readOnly = true)
    public List<ProjectResponseDTO> getAllProjects(User currentUser) {
        // STRICT default = the user's own PERSONAL workspace only (mirrors
        // TaskQueryService). Organization and crew projects are never mixed
        // into this list; they are only reachable via explicit scope/orgId/crewId.
        java.util.Set<Project> result = new java.util.HashSet<>();
        result.addAll(projectRepository.findByCreatedById(currentUser.getId()).stream()
                .filter(p -> p.getOrganization() == null && p.getCrew() == null && p.getSharedCrews().isEmpty())
                .collect(Collectors.toList()));
        result.addAll(projectRepository.findByCollaboratorsId(currentUser.getId()).stream()
                .filter(p -> p.getOrganization() == null && p.getCrew() == null && p.getSharedCrews().isEmpty())
                .collect(Collectors.toList()));
        return result.stream().map(this::toResponseDTO).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<ProjectResponseDTO> getAllProjects(User currentUser, String scope, Long orgId, Long crewId) {
        if (scope == null && orgId == null && crewId == null) {
            return getAllProjects(currentUser);
        }
        if ("PERSONAL".equalsIgnoreCase(scope)) {
            java.util.Set<Project> result = new java.util.HashSet<>();
            result.addAll(projectRepository.findByCreatedById(currentUser.getId()).stream()
                    .filter(p -> p.getOrganization() == null && p.getCrew() == null && p.getSharedCrews().isEmpty())
                    .collect(Collectors.toList()));
            result.addAll(projectRepository.findByCollaboratorsId(currentUser.getId()).stream()
                    .filter(p -> p.getOrganization() == null && p.getCrew() == null && p.getSharedCrews().isEmpty())
                    .collect(Collectors.toList()));
            return result.stream().map(this::toResponseDTO).collect(Collectors.toList());
        } else if ("ORG".equalsIgnoreCase(scope) || "ORGANIZATION".equalsIgnoreCase(scope) || orgId != null) {
            Long targetOrgId = orgId;
            if (targetOrgId == null) {
                var memberships = membershipRepository.findByUserId(currentUser.getId());
                if (memberships.isEmpty()) return java.util.Collections.emptyList();
                targetOrgId = memberships.get(0).getOrganization().getId();
            }
            if (!membershipRepository.existsByUserIdAndOrganizationId(currentUser.getId(), targetOrgId) && !currentUser.isSuperAdmin()) {
                throw new org.springframework.security.access.AccessDeniedException("User is not a member of organization " + targetOrgId);
            }
            return projectRepository.findByOrganizationId(targetOrgId).stream()
                    .filter(p -> canViewProject(currentUser, p))
                    .map(this::toResponseDTO)
                    .collect(Collectors.toList());
        } else if ("CREWS".equalsIgnoreCase(scope) || "CREW".equalsIgnoreCase(scope) || crewId != null) {
            // Union of crew-owned projects (crew FK) and personal projects
            // shared into the crew (sharedCrews join). With no crewId, returns
            // the union across ALL crews the user belongs to.
            java.util.Set<Project> crewProjects = new java.util.HashSet<>();
            if (crewId != null) {
                if (!crewMemberRepository.existsByIdCrewIdAndIdUserId(crewId, currentUser.getId()) && !currentUser.isSuperAdmin()) {
                    throw new org.springframework.security.access.AccessDeniedException("User is not a member of crew " + crewId);
                }
                crewProjects.addAll(projectRepository.findByCrewId(crewId));
                crewProjects.addAll(projectRepository.findProjectsForCrew(crewId));
            } else {
                var myCrews = crewMemberRepository.findByIdUserId(currentUser.getId());
                for (var membership : myCrews) {
                    Long cid = membership.getCrew().getId();
                    crewProjects.addAll(projectRepository.findByCrewId(cid));
                    crewProjects.addAll(projectRepository.findProjectsForCrew(cid));
                }
            }
            return crewProjects.stream()
                    .filter(p -> canViewProject(currentUser, p))
                    .map(this::toResponseDTO)
                    .collect(Collectors.toList());
        }
        return getAllProjects(currentUser);
    }

    private boolean canViewProject(User currentUser, Project p) {
        if (currentUser.isSuperAdmin()) return true;
        if (p.getCreatedBy() != null && p.getCreatedBy().getId().equals(currentUser.getId())) return true;
        if (p.getCollaborators() != null && p.getCollaborators().stream().anyMatch(c -> c.getId().equals(currentUser.getId()))) return true;
        if (p.getTeam() != null && teamMemberRepository.existsByIdTeamIdAndIdUserId(p.getTeam().getId(), currentUser.getId())) return true;
        if (p.getOrganization() != null) {
            boolean hasProjectManage = hasOrgPermission(currentUser, p.getOrganization(), PermissionCode.PROJECT_UPDATE);
            if (hasProjectManage) return true;
            
            com.example.taskflow.security.authorization.AuthorizationRequest viewReq = com.example.taskflow.security.authorization.AuthorizationRequest.builder(currentUser, PermissionCode.PROJECT_VIEW)
                    .resourceType("PROJECT")
                    .resourceId(p.getId())
                    .requiredScope(com.example.taskflow.security.ScopeType.PROJECT)
                    .context(java.util.Map.of("organizationId", p.getOrganization().getId(), "projectId", p.getId()))
                    .build();
            return authorizationEngine.authorize(viewReq).isGranted();
        }
        if (p.getSharedCrews() != null && !p.getSharedCrews().isEmpty()) {
            return p.getSharedCrews().stream().anyMatch(crew -> crewMemberRepository.existsByIdCrewIdAndIdUserId(crew.getId(), currentUser.getId()));
        }
        return false;
    }

    @Transactional(readOnly = true)
    public ProjectResponseDTO getProject(Long projectId) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new RuntimeException("Project not found"));
        return toResponseDTO(project);
    }

    @Transactional
    public ProjectResponseDTO createProject(ProjectRequestDTO dto, User currentUser) {
        Project project = new Project();
        project.setName(dto.getName());
        project.setDescription(dto.getDescription());
        project.setDueDate(dto.getDueDate());
        project.setCreatedBy(currentUser);
        project.setStatus(Project.ProjectStatus.ACTIVE);
        project.setScope(ProjectScope.PERSONAL);

        if (dto.getTeamId() != null) {
            Team team = teamRepository.findById(dto.getTeamId())
                    .orElseThrow(() -> new RuntimeException("Team not found"));
            if (!hasOrgPermission(currentUser, team.getOrganization(), PermissionCode.PROJECT_CREATE)) {
                throw new org.springframework.security.access.AccessDeniedException("You do not have permission to create organizational projects.");
            }
            project.setTeam(team);
            // Automatically set organization to team's organization
            project.setOrganization(team.getOrganization());
            project.setScope(ProjectScope.ORGANIZATION);
        } else if (dto.getOrganizationId() != null) {
            Organization org = organizationRepository.findById(dto.getOrganizationId())
                    .orElseThrow(() -> new RuntimeException("Organization not found"));
            if (!hasOrgPermission(currentUser, org, PermissionCode.PROJECT_CREATE)) {
                throw new org.springframework.security.access.AccessDeniedException("You do not have permission to create organizational projects.");
            }
            project.setOrganization(org);
            project.setScope(ProjectScope.ORGANIZATION);
        } else if (dto.getCrewId() != null) {
            Crew crew = crewRepository.findById(dto.getCrewId())
                    .orElseThrow(() -> new RuntimeException("Crew not found"));
            // Crew projects are a crew-space resource: crew membership required
            // (defense in depth - the controller gate also enforces this).
            if (!crewMemberRepository.existsByIdCrewIdAndIdUserId(dto.getCrewId(), currentUser.getId())) {
                throw new org.springframework.security.access.AccessDeniedException("You must be a member of the crew to create projects in it");
            }
            project.setCrew(crew);
            project.setScope(ProjectScope.CREW);

            if (dto.getCollaboratorIds() != null) {
                java.util.Set<User> collaborators = new java.util.HashSet<>();
                for (Long cid : dto.getCollaboratorIds()) {
                    User u = userRepository.findById(cid).orElseThrow(() -> new RuntimeException("Collaborator not found"));
                    collaborators.add(u);
                }
                project.setCollaborators(collaborators);
            }
        }

        project = projectRepository.save(project);
        if (dto.getRepoFullName() != null && !dto.getRepoFullName().isBlank()) {
            linkGithubRepo(project.getId(), dto.getRepoFullName().trim(), currentUser);
        }
        return toResponseDTO(project);
    }

    @Transactional
    public ProjectResponseDTO updateProject(Long projectId, ProjectRequestDTO dto, User currentUser) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new RuntimeException("Project not found"));

        if (dto.getName() != null) project.setName(dto.getName());
        if (dto.getDescription() != null) project.setDescription(dto.getDescription());
        if (dto.getDueDate() != null) project.setDueDate(dto.getDueDate());
        if (dto.getStatus() != null) {
            validateProjectStatusTransition(project.getStatus(), dto.getStatus());
            project.setStatus(dto.getStatus());
        }
        
        boolean changingOrgOrTeam = dto.getTeamId() != null || dto.getOrganizationId() != null;
        if (changingOrgOrTeam && project.getOrganization() != null) {
            if (!hasOrgPermission(currentUser, project.getOrganization(), PermissionCode.PROJECT_UPDATE)) {
                throw new org.springframework.security.access.AccessDeniedException("You do not have permission to move this project from its current organization.");
            }
        }

        if (dto.getTeamId() != null) {
            Team team = teamRepository.findById(dto.getTeamId())
                    .orElseThrow(() -> new RuntimeException("Team not found"));
            if (!hasOrgPermission(currentUser, team.getOrganization(), PermissionCode.PROJECT_CREATE)) {
                throw new org.springframework.security.access.AccessDeniedException("You do not have permission to create or move projects to this team.");
            }
            project.setTeam(team);
            project.setOrganization(team.getOrganization());
        } else if (dto.getOrganizationId() != null) {
            Organization org = organizationRepository.findById(dto.getOrganizationId())
                    .orElseThrow(() -> new RuntimeException("Organization not found"));
            if (!hasOrgPermission(currentUser, org, PermissionCode.PROJECT_CREATE)) {
                throw new org.springframework.security.access.AccessDeniedException("You do not have permission to create or move projects to this organization.");
            }
            project.setOrganization(org);
        } else if (dto.getCrewId() != null) {
            Crew crew = crewRepository.findById(dto.getCrewId())
                    .orElseThrow(() -> new RuntimeException("Crew not found"));
            project.setCrew(crew);
            
            if (dto.getCollaboratorIds() != null) {
                java.util.Set<User> collaborators = new java.util.HashSet<>();
                for (Long cid : dto.getCollaboratorIds()) {
                    User u = userRepository.findById(cid).orElseThrow(() -> new RuntimeException("Collaborator not found"));
                    collaborators.add(u);
                }
                project.setCollaborators(collaborators);
            }
        }

        project = projectRepository.save(project);
        return toResponseDTO(project);
    }

    /**
     * Links a connected GitHub repository to a project (idempotent). The repo must
     * already exist in the GitHub mirror (repository_connections) or the link is
     * rejected — no foreign mirror state is ever invented.
     */
    @Transactional
    public ProjectResponseDTO linkGithubRepo(Long projectId, String repoFullName, User currentUser) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new RuntimeException("Project not found"));
        requireRepoLinkAccess(project, currentUser);
        if (repoFullName == null || repoFullName.isBlank()) {
            throw new IllegalArgumentException("repoFullName is required to link a GitHub repository");
        }
        String fullName = repoFullName.trim();
        if (repositoryConnectionRepository.findByFullName(fullName).isEmpty()) {
            throw new IllegalArgumentException("GitHub repository not connected: " + fullName);
        }
        // Linear model: a repo can only be linked by a user whose own GitHub
        // identity can access it — never another user's repository.
        if (!githubUserAccessService.canAccess(currentUser, fullName)) {
            throw new IllegalArgumentException("Your GitHub account does not have access to: " + fullName);
        }
        if (!projectRepositoryLinkRepository.existsByProjectIdAndRepoFullName(projectId, fullName)) {
            ProjectRepositoryLink link = new ProjectRepositoryLink();
            link.setProject(project);
            link.setRepoFullName(fullName);
            projectRepositoryLinkRepository.save(link);
        }
        return toResponseDTO(project);
    }

    /**
     * Workspace-separated repo-link rule (org permissions are NOT used outside org
     * projects):
     * <ul>
     *   <li>Org project - org permission (PROJECT_UPDATE) via the permission engine.</li>
     *   <li>Crew project (owned by or shared to a crew) - any member of the crew may
     *       link a repo they can access (federated model: everyone brings their own).</li>
     *   <li>Personal project - only the creator.</li>
     * </ul>
     */
    private void requireRepoLinkAccess(Project project, User currentUser) {
        if (currentUser.isSuperAdmin()) {
            return;
        }
        if (project.getOrganization() != null) {
            if (!hasOrgPermission(currentUser, project.getOrganization(), PermissionCode.PROJECT_UPDATE)) {
                throw new org.springframework.security.access.AccessDeniedException(
                        "You do not have permission to link repositories in this project.");
            }
            return;
        }
        if (project.getCrew() != null) {
            if (!crewMemberRepository.existsByIdCrewIdAndIdUserId(project.getCrew().getId(), currentUser.getId())) {
                throw new org.springframework.security.access.AccessDeniedException(
                        "Only crew members can link repositories into a crew project.");
            }
            return;
        }
        if (project.getSharedCrews() != null && !project.getSharedCrews().isEmpty()) {
            boolean memberOfSharedCrew = project.getSharedCrews().stream()
                    .anyMatch(c -> crewMemberRepository.existsByIdCrewIdAndIdUserId(c.getId(), currentUser.getId()));
            if (!memberOfSharedCrew) {
                throw new org.springframework.security.access.AccessDeniedException(
                        "Only the project creator or a crew member can link repositories.");
            }
            return;
        }
        if (project.getCreatedBy() == null || !project.getCreatedBy().getId().equals(currentUser.getId())) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Only the project creator can link repositories.");
        }
    }

    /**
     * Unlink is structural: org project - org permission; otherwise the creator only
     * (or a super admin). Removing a crew SHARE is handled by CrewGithubService.
     */
    private void requireRepoUnlinkAccess(Project project, User currentUser) {
        if (currentUser.isSuperAdmin()) {
            return;
        }
        if (project.getOrganization() != null) {
            if (!hasOrgPermission(currentUser, project.getOrganization(), PermissionCode.PROJECT_UPDATE)) {
                throw new org.springframework.security.access.AccessDeniedException(
                        "You do not have permission to unlink repositories in this project.");
            }
            return;
        }
        // Crew workspace: any crew member may unlink a repo link (mirrors the link rule -
        // federated model: members bring and manage their own repos).
        if (project.getCrew() != null) {
            if (!crewMemberRepository.existsByIdCrewIdAndIdUserId(project.getCrew().getId(), currentUser.getId())) {
                throw new org.springframework.security.access.AccessDeniedException(
                        "Only crew members can unlink repositories in a crew project.");
            }
            return;
        }
        if (project.getSharedCrews() != null && !project.getSharedCrews().isEmpty()) {
            boolean memberOfSharedCrew = project.getSharedCrews().stream()
                    .anyMatch(c -> crewMemberRepository.existsByIdCrewIdAndIdUserId(c.getId(), currentUser.getId()));
            if (!memberOfSharedCrew) {
                throw new org.springframework.security.access.AccessDeniedException(
                        "Only the project creator or a crew member can unlink repositories.");
            }
            return;
        }
        if (project.getCreatedBy() == null || !project.getCreatedBy().getId().equals(currentUser.getId())) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Only the project creator can unlink repositories.");
        }
    }

    /** Removes a project's link to a GitHub repository (idempotent; mirror data untouched). */
    @Transactional
    public ProjectResponseDTO unlinkGithubRepo(Long projectId, String repoFullName, User currentUser) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new RuntimeException("Project not found"));
        requireRepoUnlinkAccess(project, currentUser);
        if (repoFullName == null || repoFullName.isBlank()) {
            throw new IllegalArgumentException("repoFullName is required to unlink a GitHub repository");
        }
        projectRepositoryLinkRepository.deleteByProjectIdAndRepoFullName(projectId, repoFullName.trim());
        // Crew sharing only follows linked repos: unlinking a repo removes its crew
        // shares and collaborator invites in this project (federated model cleanup).
        crewShareRepository.deleteByProjectIdAndRepoFullName(projectId, repoFullName.trim());
        repoInvitationRepository.deleteByProjectIdAndRepoFullName(projectId, repoFullName.trim());
        return toResponseDTO(project);
    }

    @Transactional
    public void deleteProject(Long projectId, User currentUser) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new RuntimeException("Project not found"));
        // Defense in depth: the controller's PROJECT_DELETE gate also enforces
        // this, but the service must never trust its caller blindly.
        if (project.getOrganization() != null) {
            if (!hasOrgPermission(currentUser, project.getOrganization(), PermissionCode.PROJECT_DELETE)) {
                throw new org.springframework.security.access.AccessDeniedException("You do not have permission to delete this project.");
            }
        } else if (project.getCreatedBy() == null || !project.getCreatedBy().getId().equals(currentUser.getId())) {
            throw new org.springframework.security.access.AccessDeniedException("Only the project creator can delete this project.");
        }
        taskRepository.detachProjectFromTasks(projectId);
        projectRepository.delete(project);
    }

    @Transactional
    public ProjectResponseDTO shareProjectToCrew(Long projectId, Long crewId, java.util.List<Long> collaboratorIds, User currentUser) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new RuntimeException("Project not found"));
        
        if (!project.getCreatedBy().getId().equals(currentUser.getId())) {
            throw new org.springframework.security.access.AccessDeniedException("Only the project creator can share it to a crew.");
        }

        // INVARIANT: Enterprise (org-owned) projects are a sealed vault and can
        // never be shared to a Crew. This must be checked BEFORE any mutation.
        if (project.getOrganization() != null) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Enterprise projects cannot be shared with Crews.");
        }

        if (project.getCrew() != null) {
            throw new IllegalStateException("Project is already shared with a crew. Unshare it first to share with another crew.");
        }

        Crew crew = crewRepository.findById(crewId)
                .orElseThrow(() -> new RuntimeException("Crew not found"));

        project.setCrew(crew);

        if (collaboratorIds != null) {
            java.util.Set<User> collaborators = new java.util.HashSet<>();
            for (Long cid : collaboratorIds) {
                User u = userRepository.findById(cid).orElseThrow(() -> new RuntimeException("Collaborator not found"));
                collaborators.add(u);
            }
            project.setCollaborators(collaborators);
        }

        return toResponseDTO(projectRepository.save(project));
    }

    /**
     * Revokes crew access to a shared project. Crew-created tasks under the
     * project retain their crew_id (still crew-scoped) but are decoupled from
     * the project (project_id -> null) rather than deleted, per the
     * orphaned-task-lifecycle invariant.
     */
    @Transactional
    public ProjectResponseDTO unshareProjectFromCrew(Long projectId, User currentUser) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new RuntimeException("Project not found"));

        if (!project.getCreatedBy().getId().equals(currentUser.getId())) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Only the project creator can unshare it from a crew.");
        }

        if (project.getCrew() == null && (project.getSharedCrews() == null || project.getSharedCrews().isEmpty())) {
            throw new IllegalStateException("Project is not currently shared with a crew.");
        }

        // Decouple tasks from the project without deleting them or their crew scope.
        taskRepository.detachProjectFromTasks(projectId);

        project.setCrew(null);
        if (project.getSharedCrews() != null) {
            project.getSharedCrews().clear();
        }
        project.setCollaborators(new java.util.HashSet<>());

        return toResponseDTO(projectRepository.save(project));
    }



    /**
     * Guards project status transitions against illegal jumps.
     * Permitted: ACTIVE -> COMPLETED, ACTIVE -> ARCHIVED, COMPLETED -> ARCHIVED,
     * and idempotent same-status updates. COMPLETED and ARCHIVED are terminal
     * for reactivation: no transition back to ACTIVE is allowed.
     */
    private void validateProjectStatusTransition(Project.ProjectStatus from, Project.ProjectStatus to) {
        if (from == to) return;
        boolean allowed;
        if (from == Project.ProjectStatus.ACTIVE) {
            allowed = to == Project.ProjectStatus.COMPLETED || to == Project.ProjectStatus.ARCHIVED;
        } else if (from == Project.ProjectStatus.COMPLETED) {
            allowed = to == Project.ProjectStatus.ARCHIVED;
        } else {
            allowed = false; // ARCHIVED is terminal
        }
        if (!allowed) {
            throw new IllegalStateException("Illegal project status transition: " + from + " -> " + to);
        }
    }

    public ProjectResponseDTO toResponseDTO(Project p) {
        long total = p.getTasksTotal() != null ? p.getTasksTotal() : 0L;
        long completed = p.getTasksCompleted() != null ? p.getTasksCompleted() : 0L;
        int progress = total > 0 ? (int) Math.round((completed * 100.0) / total) : 0;

        ProjectResponseDTO dto = new ProjectResponseDTO();
        dto.setId(p.getId());
        dto.setName(p.getName());
        dto.setDescription(p.getDescription());
        dto.setOrganizationId(p.getOrganization() != null ? p.getOrganization().getId() : null);
        dto.setOrganizationName(p.getOrganization() != null ? p.getOrganization().getName() : null);
        dto.setTeamId(p.getTeam() != null ? p.getTeam().getId() : null);
        dto.setTeamName(p.getTeam() != null ? p.getTeam().getName() : null);
        dto.setCreatedBy(p.getCreatedBy() != null ? p.getCreatedBy().getUsername() : null);
        dto.setStatus(p.getStatus());
        dto.setDueDate(p.getDueDate());
        dto.setTasksTotal(total);
        dto.setTasksCompleted(completed);
        dto.setProgress(progress);
        
        dto.setCrewId(p.getCrew() != null ? p.getCrew().getId() : null);
        dto.setCrewName(p.getCrew() != null ? p.getCrew().getName() : null);
        if (p.getCollaborators() != null) {
            dto.setCollaboratorIds(p.getCollaborators().stream().map(u -> u.getId()).collect(Collectors.toList()));
        } else {
            dto.setCollaboratorIds(new java.util.ArrayList<>());
        }
        
        if (p.getSharedCrews() != null) {
            dto.setSharedCrewIds(p.getSharedCrews().stream().map(c -> c.getId()).collect(java.util.stream.Collectors.toList()));
        } else {
            dto.setSharedCrewIds(new java.util.ArrayList<>());
        }
        
        dto.setLinkedGithubRepos(projectRepositoryLinkRepository
                .findByProjectIdOrderByLinkedAtAsc(p.getId())
                .stream()
                .map(ProjectRepositoryLink::getRepoFullName)
                .collect(Collectors.toList()));
        
        dto.setCreatedAt(p.getCreatedAt());
        dto.setUpdatedAt(p.getUpdatedAt());
        return dto;
    }
}