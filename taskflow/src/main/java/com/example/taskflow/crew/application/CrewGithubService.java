package com.example.taskflow.crew.application;

import com.example.taskflow.crew.domain.CrewRepoShare;
import com.example.taskflow.crew.dto.CrewRepoShareDTO;
import com.example.taskflow.crew.dto.RepoInvitationDTO;
import com.example.taskflow.crew.infrastructure.persistence.CrewMemberRepository;
import com.example.taskflow.crew.infrastructure.persistence.CrewRepoShareRepository;
import com.example.taskflow.crew.infrastructure.persistence.CrewRepository;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    private static final Logger log = LoggerFactory.getLogger(CrewGithubService.class);

    private final CrewMemberRepository crewMemberRepository;
    private final CrewRepository crewRepository;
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
            CrewRepository crewRepository,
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
        this.crewRepository = crewRepository;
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

    /**
     * Removes a share. Ownership rules (per the crew collaboration model):
     * <ul>
     *   <li>the repo owner (who shared it) can unshare their own repo;</li>
     *   <li>the crew creator can unshare ANY repo shared into their crew's projects;</li>
     *   <li>the project creator can unshare repos from their own project;</li>
     *   <li>super admin can unshare anything.</li>
     * </ul>
     */
    @Transactional
    public void unshareRepo(Long crewId, Long projectId, String repoFullName, User currentUser) {
        requireCrewMember(crewId, currentUser);
        if (repoFullName == null || repoFullName.isBlank()) {
            throw new IllegalArgumentException("repoFullName is required");
        }
        Project project = requireProject(projectId);
        boolean isCrewCreator = crewRepository.findById(crewId)
                .map(c -> c.getCreator() != null && c.getCreator().getId().equals(currentUser.getId()))
                .orElse(false);
        shareRepository.findByProjectIdAndRepoFullName(projectId, repoFullName.trim())
                .ifPresent(share -> {
                    boolean isProjectCreator = project.getCreatedBy() != null
                            && project.getCreatedBy().getId().equals(currentUser.getId());
                    boolean isRepoOwner = share.getOwnerUserId().equals(currentUser.getId());
                    if (!isRepoOwner && !isProjectCreator && !isCrewCreator && !currentUser.isSuperAdmin()) {
                        throw new IllegalArgumentException(
                                "Only the repo owner, project creator, or crew creator can unshare this repository");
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
        boolean isRepoOwner = share.getOwnerUserId().equals(currentUser.getId());
        boolean isProjectCreator = project.getCreatedBy() != null
                && project.getCreatedBy().getId().equals(currentUser.getId());
        if (!isRepoOwner && !isProjectCreator && !currentUser.isSuperAdmin()) {
            throw new IllegalArgumentException("Only the repo owner or project creator can invite collaborators");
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

    @Transactional
    public List<RepoInvitationDTO> listInvitations(Long crewId, Long projectId, User currentUser) {
        requireCrewMember(crewId, currentUser);
        List<RepoInvitation> invitations = invitationRepository.findByProjectIdOrderByInvitedAtAsc(projectId);
        for (RepoInvitation invitation : invitations) {
            if (invitation.getStatus() == RepoInvitation.Status.PENDING) {
                verifyInvitationAccepted(invitation);
            }
        }
        return invitations.stream().map(this::toInvitationDto).toList();
    }

    /**
     * PENDING invites are verified against GitHub on every list: when the invitee is
     * already a collaborator on the repo, the invite flips to ACCEPTED. This removes
     * the webhook dependency - acceptance shows up as soon as the panel is viewed.
     */
    private void verifyInvitationAccepted(RepoInvitation invitation) {
        try {
            RepositoryConnection repo = repositoryConnectionRepository
                    .findByFullName(invitation.getRepoFullName()).orElse(null);
            GithubUserConnection invitee = githubUserConnectionRepository
                    .findByUserId(invitation.getInviteeUserId()).orElse(null);
            if (repo == null || invitee == null) {
                return;
            }
            String[] parts = invitation.getRepoFullName().split("/", 2);
            boolean accepted = githubClient.checkCollaborator(
                    repo.getInstallation().getInstallationId(), parts[0], parts[1], invitee.getGithubLogin());
            if (accepted) {
                invitation.setStatus(RepoInvitation.Status.ACCEPTED);
                invitationRepository.save(invitation);
            }
        } catch (Exception e) {
            log.warn("Invitation verification skipped for {} (user {}): {}",
                    invitation.getRepoFullName(), invitation.getInviteeUserId(), e.getMessage());
        }
    }

    /**
     * Repo owner removes a collaborator from their shared repo (GitHub API) and records
     * the removal on the invitation row (status REMOVED). Ownership rules: the repo
     * owner (who shared the repo), the project creator, or a super admin may revoke a
     * collaborator - ownership grants deletion/removal rights.
     */
    @Transactional
    public RepoInvitationDTO removeCollaborator(
            Long crewId, Long projectId, String repoFullName, Long inviteeUserId, User currentUser) {
        requireCrewMember(crewId, currentUser);
        if (repoFullName == null || repoFullName.isBlank() || inviteeUserId == null) {
            throw new IllegalArgumentException("repoFullName and inviteeUserId are required");
        }
        String fullName = repoFullName.trim();
        Project project = requireProject(projectId);
        boolean isProjectCreator = project.getCreatedBy() != null
                && project.getCreatedBy().getId().equals(currentUser.getId());
        CrewRepoShare share = shareRepository.findByProjectIdAndRepoFullName(projectId, fullName)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Repository is not shared into this project: " + fullName));
        boolean isRepoOwner = share.getOwnerUserId().equals(currentUser.getId());
        if (!isRepoOwner && !isProjectCreator && !currentUser.isSuperAdmin()) {
            throw new IllegalArgumentException("Only the repo owner or project creator can remove collaborators");
        }
        RepoInvitation invitation = invitationRepository
                .findByProjectIdAndRepoFullNameAndInviteeUserId(projectId, fullName, inviteeUserId)
                .orElseThrow(() -> new IllegalArgumentException("No invitation exists for this collaborator"));
        if (invitation.getStatus() == RepoInvitation.Status.ACCEPTED) {
            RepositoryConnection repo = repositoryConnectionRepository.findByFullName(fullName)
                    .orElseThrow(() -> new IllegalArgumentException("Repository not connected: " + fullName));
            GithubUserConnection invitee = githubUserConnectionRepository.findByUserId(inviteeUserId)
                    .orElseThrow(() -> new GithubException(
                            "The collaborator has no GitHub connection", -1, "github_invitee_not_connected"));
            String[] parts = fullName.split("/", 2);
            githubClient.removeCollaborator(
                    repo.getInstallation().getInstallationId(), parts[0], parts[1], invitee.getGithubLogin());
        }
        invitation.setStatus(RepoInvitation.Status.REMOVED);
        invitationRepository.save(invitation);
        return toInvitationDto(invitation);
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
