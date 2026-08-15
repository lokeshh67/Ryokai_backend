package com.example.taskflow.crew.application;

import com.example.taskflow.crew.domain.CrewRepoShare;
import com.example.taskflow.crew.dto.CrewRepoShareDTO;
import com.example.taskflow.crew.dto.RepoInvitationDTO;
import com.example.taskflow.crew.infrastructure.persistence.CrewMemberRepository;
import com.example.taskflow.crew.infrastructure.persistence.CrewRepoShareRepository;
import com.example.taskflow.github.application.GithubClient;
import com.example.taskflow.github.application.GithubException;
import com.example.taskflow.github.application.GithubUserAccessService;
import com.example.taskflow.github.domain.GithubUserConnection;
import com.example.taskflow.github.domain.RepoInvitation;
import com.example.taskflow.github.domain.RepositoryConnection;
import com.example.taskflow.github.infrastructure.persistence.GithubUserConnectionRepository;
import com.example.taskflow.github.infrastructure.persistence.RepoInvitationRepository;
import com.example.taskflow.github.infrastructure.persistence.RepositoryConnectionRepository;
import com.example.taskflow.project.domain.Project;
import com.example.taskflow.project.infrastructure.persistence.ProjectRepository;
import com.example.taskflow.project.infrastructure.persistence.ProjectRepositoryLinkRepository;
import com.example.taskflow.user.domain.User;
import com.example.taskflow.user.infrastructure.persistence.UserRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Federated GitHub collaboration for crews: each member shares THEIR OWN repos
 * into crew projects (owner-only), and project collaborators get GitHub
 * collaborator invites issued through the app's installation token. GitHub emails
 * the invite; this service tracks the outcome.
 */
@Service
public class CrewGithubService {

    private final CrewMemberRepository crewMemberRepository;
    private final ProjectRepository projectRepository;
    private final ProjectRepositoryLinkRepository projectLinkRepository;
    private final CrewRepoShareRepository shareRepository;
    private final RepoInvitationRepository invitationRepository;
    private final RepositoryConnectionRepository repositoryConnectionRepository;
    private final GithubUserConnectionRepository githubUserConnectionRepository;
    private final GithubClient githubClient;
    private final GithubUserAccessService accessService;
    private final UserRepository userRepository;

    public CrewGithubService(
            CrewMemberRepository crewMemberRepository,
            ProjectRepository projectRepository,
            ProjectRepositoryLinkRepository projectLinkRepository,
            CrewRepoShareRepository shareRepository,
            RepoInvitationRepository invitationRepository,
            RepositoryConnectionRepository repositoryConnectionRepository,
            GithubUserConnectionRepository githubUserConnectionRepository,
            GithubClient githubClient,
            GithubUserAccessService accessService,
            UserRepository userRepository) {
        this.crewMemberRepository = crewMemberRepository;
        this.projectRepository = projectRepository;
        this.projectLinkRepository = projectLinkRepository;
        this.shareRepository = shareRepository;
        this.invitationRepository = invitationRepository;
        this.repositoryConnectionRepository = repositoryConnectionRepository;
        this.githubUserConnectionRepository = githubUserConnectionRepository;
        this.githubClient = githubClient;
        this.accessService = accessService;
        this.userRepository = userRepository;
    }

    private void requireCrewMember(Long crewId, User user) {
        if (!crewMemberRepository.existsByIdCrewIdAndIdUserId(crewId, user.getId())
                && !user.isSuperAdmin()) {
            throw new IllegalArgumentException("You are not a member of crew " + crewId);
        }
    }

    private Project requireProject(Long projectId) {
        return projectRepository.findById(projectId)
                .orElseThrow(() -> new IllegalArgumentException("Project not found: " + projectId));
    }

    /**
     * Shares the caller's OWN connected repo into a crew project. The repo must be
     * linked to the project already (project_repository_links); only the repo owner
     * can share it - collaborators can be invited, never re-share someone else's repo.
     */
    @Transactional
    public CrewRepoShareDTO shareRepo(Long crewId, Long projectId, String repoFullName, User currentUser) {
        requireCrewMember(crewId, currentUser);
        requireProject(projectId);
        if (repoFullName == null || repoFullName.isBlank()) {
            throw new IllegalArgumentException("repoFullName is required to share a repository");
        }
        String fullName = repoFullName.trim();
        if (!projectLinkRepository.existsByProjectIdAndRepoFullName(projectId, fullName)) {
            throw new IllegalArgumentException(
                    "Repository is not linked to this project: " + fullName);
        }
        if (!accessService.isRepoOwner(currentUser, fullName)) {
            throw new IllegalArgumentException(
                    "You can only share repositories you own: " + fullName);
        }
        if (!shareRepository.existsByProjectIdAndRepoFullName(projectId, fullName)) {
            CrewRepoShare share = new CrewRepoShare();
            share.setCrewId(crewId);
            share.setProjectId(projectId);
            share.setRepoFullName(fullName);
            share.setOwnerUserId(currentUser.getId());
            shareRepository.save(share);
        }
        return toShareDto(shareRepository.findByProjectIdAndRepoFullName(projectId, fullName).orElseThrow());
    }

    /** Removes a share. Only the repo owner (or crew super admin) may unshare. */
    @Transactional
    public void unshareRepo(Long crewId, Long projectId, String repoFullName, User currentUser) {
        requireCrewMember(crewId, currentUser);
        if (repoFullName == null || repoFullName.isBlank()) {
            throw new IllegalArgumentException("repoFullName is required");
        }
        shareRepository.findByProjectIdAndRepoFullName(projectId, repoFullName.trim())
                .ifPresent(share -> {
                    if (!share.getOwnerUserId().equals(currentUser.getId()) && !currentUser.isSuperAdmin()) {
                        throw new IllegalArgumentException("Only the repo owner can unshare this repository");
                    }
                    shareRepository.delete(share);
                });
    }

    @Transactional(readOnly = true)
    public List<CrewRepoShareDTO> listShares(Long crewId, Long projectId, User currentUser) {
        requireCrewMember(crewId, currentUser);
        return shareRepository.findByProjectIdOrderBySharedAtAsc(projectId).stream()
                .map(this::toShareDto)
                .toList();
    }

    /**
     * Provisions a GitHub collaborator invite for a shared repo. Runs under the app's
     * installation token for the repo's installation; GitHub emails the invite to the
     * invitee's GitHub address. The invitee must have connected their GitHub account
     * (that is how we learn their username - the GitHub API is username-based).
     */
    @Transactional
    public RepoInvitationDTO provisionInvite(
            Long crewId, Long projectId, String repoFullName, Long inviteeUserId, User currentUser) {
        requireCrewMember(crewId, currentUser);
        Project project = requireProject(projectId);
        if (repoFullName == null || repoFullName.isBlank() || inviteeUserId == null) {
            throw new IllegalArgumentException("repoFullName and inviteeUserId are required");
        }
        String fullName = repoFullName.trim();
        CrewRepoShare share = shareRepository.findByProjectIdAndRepoFullName(projectId, fullName)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Repository is not shared into this project: " + fullName));
        if (!share.getOwnerUserId().equals(currentUser.getId()) && !currentUser.isSuperAdmin()) {
            throw new IllegalArgumentException("Only the repo owner can invite collaborators");
        }
        // The invitee must actually have access to this project (collaborator or crew member).
        boolean inviteeHasProjectAccess = project.getCollaborators() != null
                && project.getCollaborators().stream().anyMatch(c -> c.getId().equals(inviteeUserId))
                || (project.getSharedCrews() != null && project.getSharedCrews().stream()
                        .anyMatch(crew -> crewMemberRepository.existsByIdCrewIdAndIdUserId(
                                crew.getId(), inviteeUserId)));
        if (!inviteeHasProjectAccess) {
            throw new IllegalArgumentException("The invited user has no access to this project");
        }
        // The repo must be in the mirror so we know its installation (token source).
        RepositoryConnection repo = repositoryConnectionRepository.findByFullName(fullName)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Repository not connected: " + fullName + " - sync repositories first"));
        // Invitee's GitHub username comes from their own connection.
        GithubUserConnection inviteeConnection = githubUserConnectionRepository.findByUserId(inviteeUserId)
                .orElseThrow(() -> new GithubException(
                        "The invited user has not connected their GitHub account - ask them to connect it first",
                        -1, "github_invitee_not_connected"));
        String[] parts = fullName.split("/", 2);
        String owner = parts[0];
        String repoName = parts[1];

        githubClient.addCollaborator(
                repo.getInstallation().getInstallationId(), owner, repoName,
                inviteeConnection.getGithubLogin());

        RepoInvitation invitation = invitationRepository
                .findByProjectIdAndRepoFullNameAndInviteeUserId(projectId, fullName, inviteeUserId)
                .orElseGet(RepoInvitation::new);
        invitation.setProjectId(projectId);
        invitation.setRepoFullName(fullName);
        invitation.setInviteeUserId(inviteeUserId);
        invitation.setStatus(RepoInvitation.Status.PENDING);
        invitationRepository.save(invitation);
        return toInvitationDto(invitation);
    }

    @Transactional(readOnly = true)
    public List<RepoInvitationDTO> listInvitations(Long crewId, Long projectId, User currentUser) {
        requireCrewMember(crewId, currentUser);
        return invitationRepository.findByProjectIdOrderByInvitedAtAsc(projectId).stream()
                .map(this::toInvitationDto)
                .toList();
    }

    private CrewRepoShareDTO toShareDto(CrewRepoShare share) {
        String ownerLogin = githubUserConnectionRepository.findByUserId(share.getOwnerUserId())
                .map(GithubUserConnection::getGithubLogin)
                .orElse(null);
        return new CrewRepoShareDTO(
                share.getCrewId(),
                share.getProjectId(),
                share.getRepoFullName(),
                share.getOwnerUserId(),
                ownerLogin,
                share.getSharedAt());
    }

    private RepoInvitationDTO toInvitationDto(RepoInvitation invitation) {
        String inviteeLogin = githubUserConnectionRepository.findByUserId(invitation.getInviteeUserId())
                .map(GithubUserConnection::getGithubLogin)
                .orElse(null);
        return new RepoInvitationDTO(
                invitation.getId(),
                invitation.getProjectId(),
                invitation.getRepoFullName(),
                invitation.getInviteeUserId(),
                inviteeLogin,
                invitation.getStatus().name(),
                invitation.getInvitedAt());
    }
}
