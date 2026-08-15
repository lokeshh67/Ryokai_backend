package com.example.taskflow.github.application;

import com.example.taskflow.github.domain.GithubInstallation;
import com.example.taskflow.github.domain.GithubUserConnection;
import com.example.taskflow.github.domain.RepositoryConnection;
import com.example.taskflow.github.infrastructure.persistence.GithubInstallationRepository;
import com.example.taskflow.github.infrastructure.persistence.GithubUserConnectionRepository;
import com.example.taskflow.github.infrastructure.persistence.RepositoryConnectionRepository;
import com.example.taskflow.user.domain.User;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Per-user GitHub visibility gate (Linear-style). The workspace mirror holds every
 * repository the GitHub App installation can see; this service intersects it with
 * the repositories the CURRENT user's GitHub identity can actually access, so user A
 * never sees user B's repositories.
 *
 * <p>Access is built from two sources:
 * <ol>
 *   <li><b>Installation-derived base set</b> — repos of installations on the user's
 *       own GitHub account (the app installation proves ownership; no OAuth API call).</li>
 *   <li><b>OAuth supplement</b> — the user's personal token adds repos where they are
 *       a collaborator. Failures degrade gracefully: only a definitive "bad
 *       credentials" 401 drops the connection (revoked grant → UI re-prompts); SSO,
 *       transient and unexplained failures keep the connection and serve the base set
 *       so the user is never locked out of their own repos.</li>
 * </ol>
 *
 * <p>Sets are cached briefly (60s); a stale cache only ever hides *new* repos for a
 * minute.
 */
@Service
public class GithubUserAccessService {

    private static final Duration ACCESS_CACHE_TTL = Duration.ofSeconds(60);
    private static final Logger log = LoggerFactory.getLogger(GithubUserAccessService.class);

    private final GithubClient githubClient;
    private final GithubUserConnectionRepository connectionRepository;
    private final GithubInstallationRepository installationRepository;
    private final RepositoryConnectionRepository repositoryRepository;
    private final org.springframework.transaction.support.TransactionTemplate transactionTemplate;

    private final com.github.benmanes.caffeine.cache.Cache<Long, Set<String>> accessCache =
            com.github.benmanes.caffeine.cache.Caffeine.newBuilder()
                    .expireAfterWrite(ACCESS_CACHE_TTL)
                    .maximumSize(1_000)
                    .build();

    public GithubUserAccessService(
            GithubClient githubClient,
            GithubUserConnectionRepository connectionRepository,
            GithubInstallationRepository installationRepository,
            RepositoryConnectionRepository repositoryRepository,
            org.springframework.transaction.support.TransactionTemplate transactionTemplate) {
        this.githubClient = githubClient;
        this.connectionRepository = connectionRepository;
        this.installationRepository = installationRepository;
        this.repositoryRepository = repositoryRepository;
        this.transactionTemplate = transactionTemplate;
    }

    /** The user's GitHub connection, if they have authorized one. */
    public Optional<GithubUserConnection> connectionFor(User user) {
        return connectionRepository.findByUserId(user.getId());
    }

    /** Full names of repos the current user's GitHub identity can access (cached 60s). */
    public Set<String> accessibleRepos(User user) {
        Set<String> cached = accessCache.getIfPresent(user.getId());
        if (cached != null) {
            return cached;
        }
        Optional<GithubUserConnection> connection = connectionFor(user);
        Set<String> names = ownInstallationRepos(connection);
        if (connection.isPresent()) {
            try {
                List<Map<String, Object>> repos =
                        githubClient.listUserRepos(connection.get().getAccessToken());
                names.addAll(repos.stream()
                        .map(r -> String.valueOf(r.get("full_name")))
                        .map(n -> n.toLowerCase(Locale.ROOT))
                        .collect(Collectors.toSet()));
            } catch (GithubException e) {
                handleOAuthFailure(user, e);
            }
        }
        accessCache.put(user.getId(), names);
        return names;
    }

    /**
     * A 401 from /user/repos is NOT always a revoked token: GitHub also returns 401
     * when the token lacks SAML SSO authorization for an organization the user
     * belongs to. Only a definitive "bad credentials" signal means the grant is dead
     * (delete the connection so the UI re-prompts authorization). SSO and unknown
     * 401s keep the connection and raise an actionable error code instead.
     */
    private void handleOAuthFailure(User user, GithubException e) {
        if (e.getStatus() != 401) {
            log.warn("GitHub /user/repos failed (status={}): {} — serving installation-derived access",
                    e.getStatus(), e.getMessage());
            return;
        }
        String msg = e.getMessage() == null ? "" : e.getMessage().toLowerCase(Locale.ROOT);
        if (msg.contains("saml") || msg.contains("sso")
                || (msg.contains("authorize") && msg.contains("organization"))) {
            accessCache.invalidate(user.getId());
            throw new GithubException(
                    "GitHub requires this app to be authorized for your organization (SAML SSO) "
                            + "- open github.com/settings/connections/applications and authorize it",
                    401, "github_sso_required");
        }
        if (msg.contains("bad credentials") || msg.contains("bad_verification_code")
                || (msg.contains("token") && msg.contains("revoked"))) {
            // The user revoked the OAuth grant on GitHub (or the token expired) — drop
            // the dead connection so the UI asks for authorization again instead of
            // failing forever. Derived deleteBy methods need an explicit tx (not covered
            // by Spring Data's implicit transactions) — use a TransactionTemplate so
            // this works even via self-invocation.
            transactionTemplate.executeWithoutResult(status ->
                    connectionRepository.deleteByUserId(user.getId()));
            accessCache.invalidate(user.getId());
            throw new GithubException(
                    "Your GitHub connection was revoked - connect your GitHub account again",
                    401, "github_reconnect_required");
        }
        // Unknown 401 (rate limits, proxies, transient network) — keep the connection
        // and serve the installation-derived set so the user is not locked out.
        accessCache.invalidate(user.getId());
        log.warn("GitHub /user/repos returned 401 ({}) — serving installation-derived access", msg);
    }

    /** Repos of installations on the user's own GitHub account (case-insensitive login match). */
    private Set<String> ownInstallationRepos(Optional<GithubUserConnection> connection) {
        if (connection.isEmpty()) {
            return new HashSet<>();
        }
        String login = connection.get().getGithubLogin();
        if (login == null || login.isBlank()) {
            return new HashSet<>();
        }
        Set<String> names = new HashSet<>();
        for (GithubInstallation installation : installationRepository.findAll()) {
            if (login.equalsIgnoreCase(installation.getAccountLogin())) {
                for (RepositoryConnection repo : repositoryRepository.findByInstallation(installation)) {
                    names.add(repo.getFullName().toLowerCase(Locale.ROOT));
                }
            }
        }
        return names;
    }

    /** Whether the user can see the given repo (case-insensitive). */
    public boolean canAccess(User user, String repoFullName) {
        if (repoFullName == null || repoFullName.isBlank()) {
            return false;
        }
        return accessibleRepos(user).contains(repoFullName.trim().toLowerCase(Locale.ROOT));
    }

    /**
     * Whether the user OWNS the repo: it lives on an installation of their own
     * GitHub account (the app installation proves ownership). Sharing repos into a
     * crew project is owner-only - collaborators can work on the repo after being
     * invited, but cannot re-share someone else's repo.
     */
    public boolean isRepoOwner(User user, String repoFullName) {
        if (repoFullName == null || repoFullName.isBlank()) {
            return false;
        }
        Optional<GithubUserConnection> connection = connectionFor(user);
        if (connection.isEmpty()) {
            return false;
        }
        String login = connection.get().getGithubLogin();
        if (login == null || login.isBlank()) {
            return false;
        }
        String fullName = repoFullName.trim();
        for (GithubInstallation installation : installationRepository.findAll()) {
            if (login.equalsIgnoreCase(installation.getAccountLogin())) {
                for (RepositoryConnection repo : repositoryRepository.findByInstallation(installation)) {
                    if (repo.getFullName().equalsIgnoreCase(fullName)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Invalidates the cached access set (called after (re-)connect). */
    public void invalidate(Long userId) {
        accessCache.invalidate(userId);
    }
}
