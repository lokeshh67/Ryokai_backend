package com.example.taskflow.github.api;

import com.example.taskflow.github.application.GithubClient;
import com.example.taskflow.github.application.GithubConnectService;
import com.example.taskflow.github.application.GithubException;
import com.example.taskflow.github.application.GithubProperties;
import com.example.taskflow.github.application.GithubSyncService;
import com.example.taskflow.github.application.GithubUserAccessService;
import com.example.taskflow.github.domain.GithubCommit;
import com.example.taskflow.github.domain.GithubInstallation;
import com.example.taskflow.github.domain.GithubPullRequest;
import com.example.taskflow.github.domain.GithubUserConnection;
import com.example.taskflow.github.domain.RepositoryConnection;
import com.example.taskflow.github.dto.CommitDTO;
import com.example.taskflow.crew.infrastructure.persistence.CrewMemberRepository;
import com.example.taskflow.crew.infrastructure.persistence.CrewRepoShareRepository;
import com.example.taskflow.github.dto.CommitListDTO;
import com.example.taskflow.github.dto.GithubConfigDTO;
import com.example.taskflow.github.dto.GithubContentItemDTO;
import com.example.taskflow.github.dto.GithubFileDTO;
import com.example.taskflow.github.dto.FileUpdateRequest;
import com.example.taskflow.github.dto.BranchCreateRequest;
import com.example.taskflow.github.dto.PullCreateRequest;
import com.example.taskflow.github.dto.InstallationDTO;
import com.example.taskflow.github.dto.PullRequestDTO;
import com.example.taskflow.github.dto.PullRequestListDTO;
import com.example.taskflow.github.dto.RepoDTO;
import com.example.taskflow.github.dto.RepoListDTO;
import com.example.taskflow.github.dto.SyncResultDTO;
import com.example.taskflow.github.infrastructure.persistence.GithubCommitRepository;
import com.example.taskflow.github.infrastructure.persistence.GithubInstallationRepository;
import com.example.taskflow.github.infrastructure.persistence.GithubPullRequestRepository;
import com.example.taskflow.github.infrastructure.persistence.RepositoryConnectionRepository;
import com.example.taskflow.user.application.UserService;
import com.example.taskflow.user.domain.User;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import jakarta.validation.Valid;

/**
 * Authenticated GitHub App API consumed by the frontend. All endpoints require the
 * usual JWT (Spring Security {@code anyRequest().authenticated()}).
 *
 * <p><b>Per-user scoping (Linear model):</b> the GitHub App installation is
 * workspace-wide, but every surface (repos / PRs / commits / links) is gated by the
 * current user's personal GitHub connection — a user only ever sees repositories
 * their own GitHub identity can access. Users with no connection get an empty,
 * "connect your GitHub account" state instead of another user's data.
 */
@RestController
@RequestMapping("/api/v1/github")
public class GithubIntegrationController {

    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(GithubIntegrationController.class);

    private final GithubProperties properties;
    private final GithubInstallationRepository installationRepository;
    private final RepositoryConnectionRepository repositoryRepository;
    private final GithubPullRequestRepository pullRequestRepository;
    private final GithubCommitRepository commitRepository;
    private final GithubSyncService syncService;
    private final GithubConnectService connectService;
    private final GithubUserAccessService accessService;
    private final GithubClient githubClient;
    private final UserService userService;
    private final CrewRepoShareRepository crewShareRepository;
    private final CrewMemberRepository crewMemberRepository;

    @Value("${app.frontend-url:http://localhost:5173}")
    private String frontendUrl;

    public GithubIntegrationController(
            GithubProperties properties,
            GithubInstallationRepository installationRepository,
            RepositoryConnectionRepository repositoryRepository,
            GithubPullRequestRepository pullRequestRepository,
            GithubCommitRepository commitRepository,
            GithubSyncService syncService,
            GithubConnectService connectService,
            GithubUserAccessService accessService,
            GithubClient githubClient,
            UserService userService,
            CrewRepoShareRepository crewShareRepository,
            CrewMemberRepository crewMemberRepository) {
        this.properties = properties;
        this.installationRepository = installationRepository;
        this.repositoryRepository = repositoryRepository;
        this.pullRequestRepository = pullRequestRepository;
        this.commitRepository = commitRepository;
        this.syncService = syncService;
        this.connectService = connectService;
        this.accessService = accessService;
        this.githubClient = githubClient;
        this.userService = userService;
        this.crewShareRepository = crewShareRepository;
        this.crewMemberRepository = crewMemberRepository;
    }

    private User currentUser(UserDetails userDetails) {
        return userService.getCurrentUser(userDetails.getUsername());
    }

    @GetMapping("/config")
    public GithubConfigDTO config(@AuthenticationPrincipal UserDetails userDetails) {
        if (!properties.isAppConfigured()) {
            return GithubConfigDTO.unconfigured();
        }
        String installUrl = properties.slug() != null && !properties.slug().isBlank()
                ? "https://github.com/apps/" + properties.slug() + "/installations/new"
                : "https://github.com/settings/installations";
        GithubUserConnection connection = accessService.connectionFor(currentUser(userDetails)).orElse(null);
        return new GithubConfigDTO(true, installUrl, connection != null, connection != null ? connection.getGithubLogin() : null);
    }

    /** Starts the per-user "Connect your GitHub account" OAuth flow. */
    @PostMapping("/connect")
    public Map<String, String> connect(@AuthenticationPrincipal UserDetails userDetails) {
        User user = currentUser(userDetails);
        return Map.of("connectUrl", connectService.startConnect(user.getId()));
    }

    /**
     * GitHub OAuth callback (public — the browser lands here after approving).
     * Validates the state bound to the Ryokai user, exchanges the code, stores the
     * connection and redirects back to the frontend.
     */
    @GetMapping("/oauth/callback")
    public ResponseEntity<Void> oauthCallback(
            @RequestParam(value = "code", required = false) String code,
            @RequestParam(value = "state", required = false) String state,
            @RequestParam(value = "error", required = false) String error) {
        if (error != null || code == null || code.isBlank()) {
            return redirectFrontend("connected=0&error=" + (error != null ? error : "missing_code"));
        }
        try {
            Map<String, Object> result = connectService.completeConnect(code, state);
            accessService.invalidate((Long) result.get("userId"));
            return redirectFrontend("connected=1&login=" + result.get("githubLogin"));
        } catch (GithubException e) {
            return redirectFrontend("connected=0&error=" + e.getMessage());
        }
    }

    private ResponseEntity<Void> redirectFrontend(String query) {
        return ResponseEntity.status(302)
                .header("Location", frontendUrl + "/app/github?" + query)
                .build();
    }

    @GetMapping("/installations")
    public List<InstallationDTO> installations(@AuthenticationPrincipal UserDetails userDetails) {
        User user = currentUser(userDetails);
        var connection = accessService.connectionFor(user);
        if (connection.isEmpty()) {
            return List.of();
        }

        // Always reconcile against GitHub: prunes dead installations, re-maps
        // connections to a same-account reinstall, and picks up new installs.
        List<GithubInstallation> list = properties.isAppConfigured()
                ? syncService.discoverAndSyncInstallations()
                : installationRepository.findAll();

        // Per-user scope: a user only sees installations on their OWN GitHub account
        // (the app installation proves ownership). Never expose the whole workspace's
        // installations to a single user - a user must not be able to enumerate every
        // installation from the network tab.
        String githubLogin = connection.get().getGithubLogin();
        return list.stream()
                .filter(i -> githubLogin != null && githubLogin.equalsIgnoreCase(i.getAccountLogin()))
                .map(i -> new InstallationDTO(
                        i.getInstallationId(),
                        i.getAccountType(),
                        i.getAccountLogin(),
                        repositoryRepository.findByInstallation(i).size()))
                .toList();
    }

    @PostMapping("/installations/{installationId}/sync")
    public SyncResultDTO syncInstallation(
            @PathVariable Long installationId,
            @AuthenticationPrincipal UserDetails userDetails) {
        User user = currentUser(userDetails);
        var connection = accessService.connectionFor(user);
        if (connection.isEmpty()) {
            throw new GithubException("Connect your GitHub account to sync installations");
        }
        String githubLogin = connection.get().getGithubLogin();
        GithubInstallation installation = installationRepository.findByInstallationId(installationId)
                .orElseThrow(() -> new GithubException("Installation not found: " + installationId));
        if (githubLogin == null || !githubLogin.equalsIgnoreCase(installation.getAccountLogin())) {
            throw new GithubException("You don't have access to this installation");
        }
        GithubSyncService.SyncResult result = syncService.syncInstallation(installationId);
        return new SyncResultDTO(result.repositories(), result.pullRequests(), result.commits());
    }

    /**
     * Backfills the mirror for every installation (repos + PRs + commits) in one
     * call. This is the "Sync repositories" action used from the project context
     * (Repositories tab, Create-from-GitHub modal) so a freshly connected GitHub
     * account can link repositories without first visiting the GitHub hub.
     *
     * <p>Each installation sync is isolated (try/catch) so one dead installation
     * never aborts the whole run. The frontend calls this with a long/no timeout
     * since a large mirror takes time; it is a manual, user-initiated action.
     */
    @PostMapping("/repos/sync")
    public SyncResultDTO syncAllRepositories(@AuthenticationPrincipal UserDetails userDetails) {
        User user = currentUser(userDetails);
        var connection = accessService.connectionFor(user);
        if (connection.isEmpty()) {
            return new SyncResultDTO(0, 0, 0);
        }
        List<GithubInstallation> installations = properties.isAppConfigured()
                ? syncService.discoverAndSyncInstallations()
                : installationRepository.findAll();
        // Per-user scope: sync only the current user's OWN installations (their
        // personal GitHub App installation). Never sync another user's data into
        // the mirror.
        String githubLogin = connection.get().getGithubLogin();
        installations = installations.stream()
                .filter(i -> githubLogin != null && githubLogin.equalsIgnoreCase(i.getAccountLogin()))
                .toList();
        int repos = 0;
        int prs = 0;
        int commits = 0;
        for (GithubInstallation installation : installations) {
            try {
                GithubSyncService.SyncResult result = syncService.syncInstallation(installation.getInstallationId());
                repos += result.repositories();
                prs += result.pullRequests();
                commits += result.commits();
            } catch (GithubException e) {
                log.warn("Sync skipped for installation {} ({}): {}",
                        installation.getInstallationId(), installation.getAccountLogin(), e.getMessage());
            }
        }
        return new SyncResultDTO(repos, prs, commits);
    }

    /**
     * Repos the CURRENT user can access (workspace mirror ∩ user's GitHub access).
     * A user with no GitHub connection gets {@code connected=false} and an empty list.
     */
    @GetMapping("/repos")
    public RepoListDTO repos(@AuthenticationPrincipal UserDetails userDetails) {
        User user = currentUser(userDetails);
        if (accessService.connectionFor(user).isEmpty()) {
            return RepoListDTO.notConnected();
        }
        Set<String> accessible = accessService.accessibleRepos(user);

        List<RepositoryConnection> connections = repositoryRepository.findAllByOrderByFullNameAsc();
        if (connections.isEmpty() && properties.isAppConfigured()) {
            syncService.discoverAndSyncInstallations();
            connections = repositoryRepository.findAllByOrderByFullNameAsc();
        }
        List<RepoDTO> repos = connections.stream()
                .filter(r -> accessible.contains(r.getFullName().toLowerCase()))
                .map(r -> new RepoDTO(
                        r.getFullName(),
                        r.isPrivateRepo(),
                        r.getDefaultBranch(),
                        r.getPermissionsJson(),
                        pullRequestRepository.countByRepoFullNameAndState(r.getFullName(), "open"),
                        pullRequestRepository.countByRepoFullNameAndMergedAtIsNotNull(r.getFullName())))
                .collect(Collectors.toList());
        return new RepoListDTO(true, repos);
    }

    /** Metadata for ONE repo (permissions/default branch) - lets crew sharing scope
     *  to the project's linked repos instead of loading the user's full repo list. */
    @GetMapping("/repos/{owner}/{repo}")
    public RepoDTO repo(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable String owner,
            @PathVariable String repo) {
        String fullName = owner + "/" + repo;
        requireRepoViewAccess(userDetails, fullName);
        RepositoryConnection connection = repositoryRepository.findByFullName(fullName)
                .orElseThrow(() -> new GithubException("Repository not connected: " + fullName));
        return new RepoDTO(
                connection.getFullName(),
                connection.isPrivateRepo(),
                connection.getDefaultBranch(),
                connection.getPermissionsJson(),
                pullRequestRepository.countByRepoFullNameAndState(fullName, "open"),
                pullRequestRepository.countByRepoFullNameAndMergedAtIsNotNull(fullName));
    }

    /** Refreshes ONE repo's metadata from GitHub (scoped sync; needs the user's own connection). */
    @PostMapping("/repos/{owner}/{repo}/refresh")
    public RepoDTO refreshRepo(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable String owner,
            @PathVariable String repo) {
        String fullName = owner + "/" + repo;
        requireRepoViewAccess(userDetails, fullName);
        syncService.syncRepositoryMetadata(fullName);
        RepositoryConnection connection = repositoryRepository.findByFullName(fullName)
                .orElseThrow(() -> new GithubException("Repository not connected: " + fullName));
        return new RepoDTO(
                connection.getFullName(),
                connection.isPrivateRepo(),
                connection.getDefaultBranch(),
                connection.getPermissionsJson(),
                pullRequestRepository.countByRepoFullNameAndState(fullName, "open"),
                pullRequestRepository.countByRepoFullNameAndMergedAtIsNotNull(fullName));
    }

    @GetMapping("/repos/{owner}/{repo}/pulls")
    public PullRequestListDTO pulls(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable String owner,
            @PathVariable String repo,
            @RequestParam(value = "state", required = false) String state,
            @RequestParam(value = "refresh", defaultValue = "false") boolean refresh) {
        String fullName = owner + "/" + repo;
        requireRepoViewAccess(userDetails, fullName);
        if (refresh) {
            // Sync runs under the app's installation token (not the user's own
            // connection), so any viewer can refresh the shared mirror - the write
            // gate stays on actual mutations (edit/commit/branch/PR).
            syncService.syncPullRequests(fullName);
        }
        List<GithubPullRequest> prs = state != null && !state.isBlank()
                ? pullRequestRepository.findByRepoFullNameAndStateOrderByUpdatedAtDesc(fullName, state)
                : pullRequestRepository.findByRepoFullNameOrderByUpdatedAtDesc(fullName);
        return new PullRequestListDTO(fullName, prs.stream().map(this::toDto).toList());
    }

    @GetMapping("/repos/{owner}/{repo}/commits")
    public CommitListDTO commits(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable String owner,
            @PathVariable String repo,
            @RequestParam(value = "branch", required = false) String branch,
            @RequestParam(value = "refresh", defaultValue = "false") boolean refresh) {
        String fullName = owner + "/" + repo;
        requireRepoViewAccess(userDetails, fullName);
        if (refresh) {
            syncService.syncCommits(fullName);
        }
        List<GithubCommit> commits = branch != null && !branch.isBlank()
                ? commitRepository.findByRepoFullNameAndBranchOrderByCommittedAtDesc(fullName, branch)
                : commitRepository.findByRepoFullNameOrderByCommittedAtDesc(fullName);
        return new CommitListDTO(fullName, commits.stream().map(this::toDto).toList());
    }

    /** Read-only file browser: directory listing of a repository (Contents API). */
    @GetMapping("/repos/{owner}/{repo}/contents")
    public List<GithubContentItemDTO> contents(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable String owner,
            @PathVariable String repo,
            @RequestParam(value = "path", required = false) String path) {
        String fullName = owner + "/" + repo;
        requireRepoViewAccess(userDetails, fullName);
        Long installationId = installationIdFor(fullName);
        return githubClient.getContents(installationId, owner, repo, path);
    }

    /** Reads a single file (metadata + sha + decoded content). */
    @GetMapping("/repos/{owner}/{repo}/file")
    public GithubFileDTO file(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable String owner,
            @PathVariable String repo,
            @RequestParam String path,
            @RequestParam(value = "ref", required = false) String ref) {
        String fullName = owner + "/" + repo;
        requireRepoViewAccess(userDetails, fullName);
        String defaultBranch = repositoryRepository.findByFullName(fullName)
                .map(RepositoryConnection::getDefaultBranch)
                .orElse(null);
        java.util.Map<String, Object> f = githubClient.getFile(installationIdFor(fullName), owner, repo, path, ref);
        if (f == null || f.get("type") != null && !"file".equals(f.get("type"))) {
            throw new GithubException("File not found: " + path);
        }
        String encoding = str(f.get("encoding"));
        String content = "base64".equals(encoding) && f.get("content") instanceof String b64
                ? new String(java.util.Base64.getMimeDecoder().decode(b64), java.nio.charset.StandardCharsets.UTF_8)
                : str(f.get("content"));
        return new GithubFileDTO(
                str(f.get("name")),
                str(f.get("path")),
                f.get("size") instanceof Number n ? n.longValue() : 0L,
                str(f.get("sha")),
                content,
                "utf-8",
                defaultBranch);
    }

    /** Creates or updates a file (Contents write API). */
    @PutMapping("/repos/{owner}/{repo}/file")
    public java.util.Map<String, Object> writeFile(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable String owner,
            @PathVariable String repo,
            @Valid @RequestBody FileUpdateRequest request) {
        String fullName = owner + "/" + repo;
        requireRepoWriteAccess(userDetails, fullName);
        String b64 = java.util.Base64.getEncoder().encodeToString(
                request.content().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return githubClient.updateFile(installationIdFor(fullName), owner, repo, request.path(),
                request.message(), b64, request.branch(), request.sha());
    }

    /** Creates a branch from a base branch. */
    @PostMapping("/repos/{owner}/{repo}/branches")
    public java.util.Map<String, Object> createBranch(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable String owner,
            @PathVariable String repo,
            @Valid @RequestBody BranchCreateRequest request) {
        String fullName = owner + "/" + repo;
        requireRepoWriteAccess(userDetails, fullName);
        return githubClient.createBranch(installationIdFor(fullName), owner, repo, request.name(), request.base());
    }

    /** Opens a pull request and syncs it into the workspace mirror so it shows everywhere. */
    @PostMapping("/repos/{owner}/{repo}/pulls")
    public java.util.Map<String, Object> openPullRequest(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable String owner,
            @PathVariable String repo,
            @Valid @RequestBody PullCreateRequest request) {
        String fullName = owner + "/" + repo;
        requireRepoWriteAccess(userDetails, fullName);
        java.util.Map<String, Object> pr = githubClient.openPullRequest(
                installationIdFor(fullName), owner, repo, request.title(), request.body(), request.head(), request.base());
        Object number = pr != null ? pr.get("number") : null;
        if (number instanceof Number n) {
            try {
                syncService.syncSinglePullRequest(fullName, n.intValue());
            } catch (Exception e) {
                log.warn("Opened PR #{} but mirror sync failed: {}", n, e.getMessage());
            }
        }
        return pr;
    }

    private static String str(Object o) {
        return o instanceof String s ? s : null;
    }

    @PostMapping("/repos/{owner}/{repo}/pulls/{number}/refresh")
    public PullRequestDTO refreshPullRequest(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable String owner,
            @PathVariable String repo,
            @PathVariable int number) {
        String fullName = owner + "/" + repo;
        requireRepoViewAccess(userDetails, fullName);
        syncService.syncSinglePullRequest(fullName, number);
        return pullRequestRepository
                .findByRepoFullNameAndPrNumber(fullName, number)
                .map(this::toDto)
                .orElseThrow(() -> new GithubException("Pull request not found"));
    }

    /**
     * View gate: the workspace mirror must know the repo AND either (1) the
     * current user's GitHub identity can access it, or (2) the repo is shared
     * into a crew the user belongs to (federated crew view). Crew members
     * WITHOUT a GitHub connection can therefore view crew-shared repos but
     * cannot act on them - write actions go through {@link #requireRepoWriteAccess}.
     */
    private void requireRepoViewAccess(UserDetails userDetails, String fullName) {
        User user = currentUser(userDetails);
        RepositoryConnection repo = repositoryRepository.findByFullName(fullName)
                .orElseThrow(() -> new GithubException("Repository not connected: " + fullName));
        // PUBLIC repos follow the GitHub model: any authenticated Ryokai user can
        // VIEW them - no GitHub connection and no collaborator invite needed. This
        // is what lets crew members (even without GitHub) browse linked repos.
        if (!repo.isPrivateRepo()) {
            return;
        }
        if (accessService.canAccess(user, fullName)) {
            return;
        }
        if (hasCrewShareView(user, fullName)) {
            return;
        }
        throw new GithubException("You don't have access to this repository: " + fullName);
    }

    /**
     * Write gate: acting on a repository (edit/commit/branch/PR/refresh) requires
     * the current user's own GitHub connection - a crew member without GitHub can
     * view crew-shared repos but cannot mutate them.
     */
    private void requireRepoWriteAccess(UserDetails userDetails, String fullName) {
        User user = currentUser(userDetails);
        if (accessService.connectionFor(user).isEmpty()) {
            throw new GithubException("Connect your GitHub account to act on repositories");
        }
        if (repositoryRepository.findByFullName(fullName).isEmpty()) {
            throw new GithubException("Repository not connected: " + fullName);
        }
        if (!accessService.canAccess(user, fullName)) {
            throw new GithubException("You don't have access to this repository: " + fullName);
        }
    }

    /** True when the repo is shared into a crew the user is a member of. */
    private boolean hasCrewShareView(User user, String fullName) {
        for (com.example.taskflow.crew.domain.CrewRepoShare share : crewShareRepository.findByRepoFullName(fullName)) {
            if (crewMemberRepository.existsByIdCrewIdAndIdUserId(share.getCrewId(), user.getId())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Scalar fetch of the installation id - NEVER via a detached entity's lazy
     * {@code installation} proxy (LazyInitializationException outside a session).
     */
    private Long installationIdFor(String fullName) {
        return repositoryRepository.findInstallationIdByFullName(fullName)
                .orElseThrow(() -> new GithubException("Repository not connected: " + fullName));
    }

    @org.springframework.web.bind.annotation.ExceptionHandler(GithubException.class)
    public ResponseEntity<java.util.Map<String, String>> handleException(GithubException e) {
        // GitHub failures map to 400/401 responses here, which otherwise leave no
        // trace in the logs - log them so a frontend "Something went wrong" can be
        // diagnosed from the backend side.
        log.warn("GitHub integration error (status={}, code={}): {}",
                e.getStatus(), e.getErrorCode(), e.getMessage());
        if (e.getStatus() == 401) {
            // 401 carries a machine-readable code set by the throwing site:
            //   github_reconnect_required - revoked OAuth grant (connection dropped)
            //   github_sso_required       - token fine, org needs SAML authorization
            //   github_app_config_invalid - GitHub App JWT rejected (bad credentials)
            // Anything else is a generic github_error - never default to
            // "reconnect required": that would wrongly route the user into the OAuth
            // connect loop for unrelated failures.
            String code = e.getErrorCode() != null ? e.getErrorCode() : "github_error";
            return ResponseEntity.status(401).body(java.util.Map.of(
                    "error", code,
                    "message", e.getMessage()));
        }
        return ResponseEntity.badRequest()
                .body(java.util.Map.of("error", "github_error", "message", e.getMessage()));
    }

    private PullRequestDTO toDto(GithubPullRequest pr) {
        return new PullRequestDTO(
                pr.getPrNumber(),
                pr.getTitle(),
                pr.getState(),
                pr.isDraft(),
                pr.getAuthorLogin(),
                pr.getHtmlUrl(),
                pr.getHeadSha(),
                pr.getBaseBranch(),
                pr.getAdditions(),
                pr.getDeletions(),
                pr.getChangedFiles(),
                pr.getCreatedAt() != null ? pr.getCreatedAt().toString() : null,
                pr.getUpdatedAt() != null ? pr.getUpdatedAt().toString() : null,
                pr.getMergedAt() != null ? pr.getMergedAt().toString() : null);
    }

    private CommitDTO toDto(GithubCommit c) {
        return new CommitDTO(
                c.getSha(),
                c.getMessage(),
                c.getAuthorName(),
                c.getAuthorLogin(),
                c.getAvatarUrl(),
                c.getHtmlUrl(),
                c.getBranch(),
                c.getCommittedAt() != null ? c.getCommittedAt().toString() : null);
    }
}
