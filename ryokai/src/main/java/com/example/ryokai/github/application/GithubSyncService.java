package com.example.ryokai.github.application;

import com.example.ryokai.github.domain.GithubCommit;
import com.example.ryokai.github.domain.GithubInstallation;
import com.example.ryokai.github.domain.GithubPullRequest;
import com.example.ryokai.github.domain.RepositoryConnection;
import com.example.ryokai.github.infrastructure.persistence.GithubCommitRepository;
import com.example.ryokai.github.infrastructure.persistence.GithubInstallationRepository;
import com.example.ryokai.github.infrastructure.persistence.GithubPullRequestRepository;
import com.example.ryokai.github.infrastructure.persistence.RepositoryConnectionRepository;
import com.example.ryokai.integration.websocket.RealtimeBroadcaster;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Keeps the local PR/commit mirror in sync with GitHub. Two entry points:
 *
 * <ul>
 *   <li>webhooks (push / pull_request / installation) - incremental, near-real-time;</li>
 *   <li>manual sync (installation repositories, per-repo PR/commit refresh) - backfill.</li>
 * </ul>
 *
 * <p>After every meaningful change a STOMP broadcast is sent to
 * {@code /topic/github/{owner}/{repo}}, which the frontend consumes for live updates.
 */
@Service
public class GithubSyncService {

    private static final Logger log = LoggerFactory.getLogger(GithubSyncService.class);

    private final GithubInstallationRepository installationRepository;
    private final RepositoryConnectionRepository repositoryRepository;
    private final GithubPullRequestRepository pullRequestRepository;
    private final GithubCommitRepository commitRepository;
    private final GithubClient githubClient;
    private final RealtimeBroadcaster realtimeBroadcaster;
    private final TransactionTemplate transactionTemplate;

    /**
     * Serializes sync operations that mutate repository_connections. A sync holds a DB
     * transaction open across slow GitHub HTTP calls; if a concurrent refresh tried to
     * update the same repository_connections row it would block on the row lock and hit
     * the database statement_timeout. Taking this lock BEFORE opening a transaction means
     * only one sync mutates the mirror at a time, so no row-lock wait can time out.
     */
    private final ReentrantLock syncLock = new ReentrantLock(true);

    public GithubSyncService(
            GithubInstallationRepository installationRepository,
            RepositoryConnectionRepository repositoryRepository,
            GithubPullRequestRepository pullRequestRepository,
            GithubCommitRepository commitRepository,
            GithubClient githubClient,
            RealtimeBroadcaster realtimeBroadcaster,
            PlatformTransactionManager transactionManager) {
        this.installationRepository = installationRepository;
        this.repositoryRepository = repositoryRepository;
        this.pullRequestRepository = pullRequestRepository;
        this.commitRepository = commitRepository;
        this.githubClient = githubClient;
        this.realtimeBroadcaster = realtimeBroadcaster;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    private <T> T withSyncLock(java.util.function.Supplier<T> action) {
        syncLock.lock();
        try {
            return action.get();
        } finally {
            syncLock.unlock();
        }
    }

    // ------------------------------------------------------------------
    @Transactional
    public List<GithubInstallation> discoverAndSyncInstallations() {
        try {
            List<Map<String, Object>> appInstallations = githubClient.listAppInstallations();
            // Upsert live installations first so dead ones can be re-mapped to a
            // same-account replacement (reinstall case) instead of losing data.
            for (Map<String, Object> payload : appInstallations) {
                upsertInstallation(payload);
            }
            Set<Long> liveIds = appInstallations.stream()
                    .map(p -> {
                        Object id = p.get("id");
                        return id instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(id));
                    })
                    .collect(java.util.stream.Collectors.toSet());
            // Prune local installations GitHub no longer has (app uninstalled). The
            // app-level installation list is authoritative; stale rows would keep
            // pointing at dead installations and 404 on every token mint.
            for (GithubInstallation local : installationRepository.findAll()) {
                if (liveIds.contains(local.getInstallationId())) {
                    continue;
                }
                GithubInstallation replacement = installationRepository.findAll().stream()
                        .filter(alt -> liveIds.contains(alt.getInstallationId()))
                        .filter(alt -> alt.getAccountId() != null && alt.getAccountId().equals(local.getAccountId())
                                || alt.getAccountLogin() != null
                                        && alt.getAccountLogin().equalsIgnoreCase(local.getAccountLogin()))
                        .findFirst()
                        .orElse(null);
                if (replacement != null) {
                    for (RepositoryConnection conn : repositoryRepository.findByInstallation(local)) {
                        conn.setInstallation(replacement);
                        repositoryRepository.save(conn);
                    }
                    log.info("Re-mapped connections from dead installation {} to live {} (same account)",
                            local.getInstallationId(), replacement.getInstallationId());
                } else {
                    for (RepositoryConnection conn : repositoryRepository.findByInstallation(local)) {
                        repositoryRepository.delete(conn);
                    }
                }
                installationRepository.delete(local);
                log.info("Pruned stale installation {} ({}), not present on GitHub anymore",
                        local.getInstallationId(), local.getAccountLogin());
            }
        } catch (Exception e) {
            log.warn("Failed to auto-discover GitHub App installations: {}", e.getMessage());
        }
        return installationRepository.findAll();
    }

    @Transactional
    public void upsertInstallation(Map<String, Object> installationPayload) {
        GithubInstallation installation =
                GithubMappings.installationFromPayload(installationPayload);
        GithubInstallation existing =
                installationRepository.findByInstallationId(installation.getInstallationId())
                        .orElse(null);
        if (existing == null) {
            installationRepository.save(installation);
        } else {
            existing.setAccountType(installation.getAccountType());
            existing.setAccountLogin(installation.getAccountLogin());
            existing.setAccountId(installation.getAccountId());
            installationRepository.save(existing);
        }
        // Deliberately NO repository walk here: discovery must stay cheap (it runs on
        // every /installations fetch and window-focus refetch). Repos are mirrored in
        // the explicit sync paths (syncInstallation / syncInstallationRepositories).
    }

    @Transactional
    public void removeInstallation(Long installationId) {
        installationRepository.findByInstallationId(installationId).ifPresent(installationRepository::delete);
        log.info("Removed GitHub installation {}", installationId);
    }

    @Transactional
    public void syncInstallationRepositories(GithubInstallation installation) {
        List<Map<String, Object>> repos = githubClient.listInstallationRepositories(installation.getInstallationId());
        for (Map<String, Object> repo : repos) {
            RepositoryConnection connection =
                    GithubMappings.repoFromPayload(repo, installation);
            repositoryRepository.findByFullName(connection.getFullName())
                    .ifPresentOrElse(
                            existing -> {
                                existing.setOwner(connection.getOwner());
                                existing.setName(connection.getName());
                                existing.setPrivateRepo(connection.isPrivateRepo());
                                existing.setDefaultBranch(connection.getDefaultBranch());
                                existing.setPermissionsJson(connection.getPermissionsJson());
                                existing.setSyncedAt(java.time.LocalDateTime.now());
                                repositoryRepository.save(existing);
                            },
                            () -> repositoryRepository.save(connection));
        }
        // Remove repo connections the installation no longer grants access to.
        // Safety: only prune when the live list is non-empty - an empty or failed
        // response must never wipe the mirror (2026-08-13: wiped 29 repos when
        // GitHub returned a single repo).
        if (!repos.isEmpty()) {
            List<String> liveNames = repos.stream()
                    .map(r -> String.valueOf(r.get("full_name")))
                    .toList();
            for (RepositoryConnection existing : repositoryRepository.findByInstallation(installation)) {
                if (!liveNames.contains(existing.getFullName())) {
                    repositoryRepository.delete(existing);
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Pull requests & commits
    // ------------------------------------------------------------------

    @Transactional
    public void upsertPullRequest(Map<String, Object> prPayload, String repoFullName) {
        Integer number = prPayload.get("number") instanceof Number n ? n.intValue()
                : Integer.parseInt(String.valueOf(prPayload.get("number")));
        GithubPullRequest pr = pullRequestRepository
                .findByRepoFullNameAndPrNumber(repoFullName, number)
                .orElseGet(GithubPullRequest::new);
        boolean isNew = pr.getId() == null;
        String prevState = pr.getState();
        String prevTitle = pr.getTitle();
        boolean prevDraft = pr.isDraft();
        GithubMappings.applyPullRequestPayload(pr, prPayload, repoFullName);
        boolean changed = isNew
                || !java.util.Objects.equals(prevState, pr.getState())
                || !java.util.Objects.equals(prevTitle, pr.getTitle())
                || prevDraft != pr.isDraft();
        pullRequestRepository.save(pr);
        // Broadcast ONLY on a real change. A no-op sync must not trigger the
        // frontend's invalidate -> refetch (refresh:true) -> sync -> broadcast loop.
        if (changed) {
            broadcast(repoFullName, "pull_request", pr.getPrNumber(), pr.getState());
        }
    }

    @Transactional
    public void upsertCommits(List<Map<String, Object>> commitPayloads, String repoFullName, String branch) {
        if (commitPayloads == null || commitPayloads.isEmpty()) {
            return;
        }
        int saved = 0;
        int newCommits = 0;
        for (Map<String, Object> payload : commitPayloads) {
            GithubCommit commit = commitRepository
                    .findFirstByRepoFullNameAndShaOrderByCommittedAtDescIdDesc(
                            repoFullName, String.valueOf(payload.get("sha")))
                    .orElseGet(GithubCommit::new);
            if (commit.getId() == null) {
                newCommits++;
            }
            GithubMappings.applyCommitPayload(commit, payload, repoFullName, branch);
            commitRepository.save(commit);
            saved++;
        }
        // Commits are immutable: only a genuinely new commit is worth broadcasting.
        if (newCommits > 0) {
            broadcast(repoFullName, "commits", saved, branch);
        }
    }

    // ------------------------------------------------------------------
    // Live backfill (manual refresh)
    // ------------------------------------------------------------------

    /** Pulls all repos + latest PRs/commits for one installation from the GitHub API. */
    public SyncResult syncInstallation(Long installationId) {
        return withSyncLock(() -> {
            GithubInstallation installation = installationRepository
                    .findByInstallationId(installationId)
                    .orElseThrow(() -> new GithubException("Installation not found: " + installationId));

            try {
                transactionTemplate.executeWithoutResult(status -> syncInstallationRepositories(installation));
            } catch (GithubException e) {
                if (!isNotInstalled(e)) {
                    throw e;
                }
                // Installation died (app reinstalled) - reconcile and retry once.
                transactionTemplate.executeWithoutResult(status -> discoverAndSyncInstallations());
                GithubInstallation reconciled = installationRepository.findByInstallationId(installationId)
                        .orElseThrow(() -> new GithubException("Installation not found: " + installationId));
                transactionTemplate.executeWithoutResult(status -> syncInstallationRepositories(reconciled));
                return syncPrsAndCommits(reconciled);
            }
            return syncPrsAndCommits(installation);
        });
    }

    /** Syncs PRs + commits for every repo under one installation, one short transaction per repo. */
    private SyncResult syncPrsAndCommits(GithubInstallation installation) {
        List<String> fullNames = transactionTemplate.execute(status ->
                repositoryRepository.findByInstallation(installation).stream()
                        .map(RepositoryConnection::getFullName)
                        .toList());

        int prs = 0;
        int commits = 0;
        // Per-repo resilience: one empty/broken repo must NOT roll back the whole sync.
        for (String fullName : fullNames) {
            try {
                prs += transactionTemplate.execute(status -> syncPullRequests(fullName));
            } catch (GithubException e) {
                log.warn("PR sync skipped for {}: {}", fullName, e.getMessage());
            }
            try {
                commits += transactionTemplate.execute(status -> syncCommits(fullName));
            } catch (GithubException e) {
                log.warn("Commit sync skipped for {}: {}", fullName, e.getMessage());
            }
        }
        return new SyncResult(fullNames.size(), prs, commits);
    }

    public record SyncResult(int repositories, int pullRequests, int commits) {}

    /** Refreshes ONE repo's metadata (permissions/default branch) from GitHub. */
    public int syncRepositoryMetadata(String repoFullName) {
        return withSyncLock(() -> transactionTemplate.execute(status -> withLiveRepo(repoFullName, repo -> {
            Map<String, Object> payload = githubClient.getRepository(
                    repo.getInstallation().getInstallationId(), repo.getOwner(), repo.getName());
            RepositoryConnection fresh = GithubMappings.repoFromPayload(payload, repo.getInstallation());
            repo.setPrivateRepo(fresh.isPrivateRepo());
            repo.setDefaultBranch(fresh.getDefaultBranch());
            repo.setPermissionsJson(fresh.getPermissionsJson());
            repo.setSyncedAt(java.time.LocalDateTime.now());
            repositoryRepository.save(repo);
            return 1;
        })));
    }

    @Transactional
    public int syncPullRequests(String repoFullName) {
        return withLiveRepo(repoFullName, repo -> {
            List<Map<String, Object>> pulls = githubClient.listPullRequests(
                    repo.getInstallation().getInstallationId(), repo.getOwner(), repo.getName());
            for (Map<String, Object> pull : pulls) {
                upsertPullRequest(pull, repo.getFullName());
            }
            return pulls.size();
        });
    }

    @Transactional
    public int syncCommits(String repoFullName) {
        return withLiveRepo(repoFullName, repo -> {
            List<Map<String, Object>> commits;
            try {
                commits = githubClient.listCommits(
                        repo.getInstallation().getInstallationId(), repo.getOwner(), repo.getName(), null);
            } catch (GithubException e) {
                // An empty repo has no commits - GitHub answers 409 "Git Repository is
                // empty". Treat that as zero commits, not an error.
                if (e.getStatus() == 409 && e.getMessage() != null
                        && e.getMessage().toLowerCase(java.util.Locale.ROOT).contains("empty")) {
                    return 0;
                }
                throw e;
            }
            upsertCommits(commits, repo.getFullName(), null);
            return commits.size();
        });
    }

    @Transactional
    public int syncSinglePullRequest(String repoFullName, int number) {
        return withLiveRepo(repoFullName, repo -> {
            Map<String, Object> pull = githubClient.getPullRequest(
                    repo.getInstallation().getInstallationId(), repo.getOwner(), repo.getName(), number);
            upsertPullRequest(pull, repo.getFullName());
            return 1;
        });
    }

    /** Runs a repo-sync action, retrying once after installation reconciliation when
     * GitHub reports the installation gone (404 on token mint - e.g. app reinstall). */
    private int withLiveRepo(String repoFullName, Function<RepositoryConnection, Integer> action) {
        RepositoryConnection repo = repositoryRepository.findByFullName(repoFullName)
                .orElseThrow(() -> new GithubException("Repository not connected: " + repoFullName));
        try {
            return action.apply(repo);
        } catch (GithubException e) {
            if (!isNotInstalled(e)) {
                throw e;
            }
            discoverAndSyncInstallations();
            RepositoryConnection fresh = repositoryRepository.findByFullName(repoFullName)
                    .orElseThrow(() -> new GithubException("Repository not connected: " + repoFullName));
            return action.apply(fresh);
        }
    }

    private boolean isNotInstalled(GithubException e) {
        return e.getMessage() != null && e.getMessage().contains("not installed");
    }

    // ------------------------------------------------------------------

    private void broadcast(String repoFullName, String type, Object detail, Object state) {
        try {
            // LinkedHashMap: Map.of would NPE on a null value (branch is null for
            // default-branch commit syncs) and kill the realtime feed silently.
            java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
            payload.put("type", type);
            payload.put("detail", detail);
            payload.put("state", state);
            payload.put("at", java.time.Instant.now().toString());
            realtimeBroadcaster.broadcastGithubEvent(repoFullName, payload);
        } catch (Exception e) {
            log.warn("GitHub realtime broadcast failed for {}: {}", repoFullName, e.getMessage());
        }
    }
}
