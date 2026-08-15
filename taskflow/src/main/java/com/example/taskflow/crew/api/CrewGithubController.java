package com.example.taskflow.crew.api;

import com.example.taskflow.crew.application.CrewGithubService;
import com.example.taskflow.crew.dto.CrewRepoShareDTO;
import com.example.taskflow.crew.dto.RepoInvitationDTO;
import com.example.taskflow.crew.dto.RepoInviteRequest;
import com.example.taskflow.crew.dto.RepoShareRequest;
import com.example.taskflow.user.application.UserService;
import com.example.taskflow.user.domain.User;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Federated GitHub collaboration for crews: owner-only repo sharing into crew
 * projects + GitHub collaborator invite provisioning for project collaborators.
 * Org permission rules do NOT apply here - access is crew membership + repo
 * ownership (the federated model).
 */
@RestController
@RequestMapping("/api/v1/crew/{crewId}/projects/{projectId}")
public class CrewGithubController {

    private final CrewGithubService crewGithubService;
    private final UserService userService;

    public CrewGithubController(CrewGithubService crewGithubService, UserService userService) {
        this.crewGithubService = crewGithubService;
        this.userService = userService;
    }

    private User currentUser(UserDetails userDetails) {
        return userService.getCurrentUser(userDetails.getUsername());
    }

    /** Owner shares their own linked repo into the crew project. */
    @PostMapping("/repo-shares")
    public ResponseEntity<CrewRepoShareDTO> shareRepo(
            @PathVariable Long crewId,
            @PathVariable Long projectId,
            @Valid @RequestBody RepoShareRequest request,
            @AuthenticationPrincipal UserDetails userDetails) {
        return ResponseEntity.ok(crewGithubService.shareRepo(
                crewId, projectId, request.repoFullName(), currentUser(userDetails)));
    }

    @GetMapping("/repo-shares")
    public List<CrewRepoShareDTO> listShares(
            @PathVariable Long crewId,
            @PathVariable Long projectId,
            @AuthenticationPrincipal UserDetails userDetails) {
        return crewGithubService.listShares(crewId, projectId, currentUser(userDetails));
    }

    @DeleteMapping("/repo-shares/{owner}/{repo}")
    public ResponseEntity<Void> unshareRepo(
            @PathVariable Long crewId,
            @PathVariable Long projectId,
            @PathVariable String owner,
            @PathVariable String repo,
            @AuthenticationPrincipal UserDetails userDetails) {
        crewGithubService.unshareRepo(crewId, projectId, owner + "/" + repo, currentUser(userDetails));
        return ResponseEntity.noContent().build();
    }

    /** Repo owner provisions a GitHub collaborator invite for a project collaborator. */
    @PostMapping("/repo-invitations")
    public ResponseEntity<RepoInvitationDTO> provisionInvite(
            @PathVariable Long crewId,
            @PathVariable Long projectId,
            @Valid @RequestBody RepoInviteRequest request,
            @AuthenticationPrincipal UserDetails userDetails) {
        return ResponseEntity.ok(crewGithubService.provisionInvite(
                crewId, projectId, request.repoFullName(), request.inviteeUserId(),
                currentUser(userDetails)));
    }

    @GetMapping("/repo-invitations")
    public List<RepoInvitationDTO> listInvitations(
            @PathVariable Long crewId,
            @PathVariable Long projectId,
            @AuthenticationPrincipal UserDetails userDetails) {
        return crewGithubService.listInvitations(crewId, projectId, currentUser(userDetails));
    }

    /** Repo owner removes an accepted collaborator from their shared repo. */
    @DeleteMapping("/repo-invitations/{owner}/{repo}/{inviteeUserId}")
    public ResponseEntity<RepoInvitationDTO> removeCollaborator(
            @PathVariable Long crewId,
            @PathVariable Long projectId,
            @PathVariable String owner,
            @PathVariable String repo,
            @PathVariable Long inviteeUserId,
            @AuthenticationPrincipal UserDetails userDetails) {
        return ResponseEntity.ok(crewGithubService.removeCollaborator(
                crewId, projectId, owner + "/" + repo, inviteeUserId, currentUser(userDetails)));
    }
}
