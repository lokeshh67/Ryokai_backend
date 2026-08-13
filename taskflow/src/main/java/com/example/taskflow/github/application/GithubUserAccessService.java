package com.example.taskflow.github.application;

import com.example.taskflow.github.domain.GithubUserConnection;
import com.example.taskflow.github.infrastructure.persistence.GithubUserConnectionRepository;
import com.example.taskflow.user.domain.User;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * Per-user GitHub visibility gate (Linear-style). The workspace mirror holds every
 * repository the GitHub App installation can see; this service intersects it with
 * the repositories the CURRENT user's GitHub identity can actually access, so user A
 * never sees user B's repositories.
 *
 * <p>User repo lists are cached briefly (60s) to avoid hammering the GitHub API on
 * every request; a stale cache only ever hides *new* repos for a minute.
 */
@Service
public class GithubUserAccessService {

    private static final Duration ACCESS_CACHE_TTL = Duration.ofSeconds(60);

    private final GithubClient githubClient;
    private final GithubUserConnectionRepository connectionRepository;
    private final org.springframework.transaction.support.TransactionTemplate transactionTemplate;

    private final com.github.benmanes.caffeine.cache.Cache<Long, Set<String>> accessCache =
            com.github.benmanes.caffeine.cache.Caffeine.newBuilder()
                    .expireAfterWrite(ACCESS_CACHE_TTL)
                    .maximumSize(1_000)
                    .build();

    public GithubUserAccessService(
            GithubClient githubClient,
            GithubUserConnectionRepository connectionRepository,
            org.springframework.transaction.support.TransactionTemplate transactionTemplate) {
        this.githubClient = githubClient;
        this.connectionRepository = connectionRepository;
        this.transactionTemplate = transactionTemplate;
    }

    /** The user's GitHub connection, if they have authorized one. */
    public java.util.Optional<GithubUserConnection> connectionFor(User user) {
        return connectionRepository.findByUserId(user.getId());
    }

    /** Full names of repos the current user's GitHub identity can access (cached 60s). */
    public Set<String> accessibleRepos(User user) {
        Set<String> cached = accessCache.getIfPresent(user.getId());
        if (cached != null) {
            return cached;
        }
        Set<String> names = connectionFor(user)
                .map(conn -> {
                    try {
                        List<Map<String, Object>> repos = githubClient.listUserRepos(conn.getAccessToken());
                        return repos.stream()
                                .map(r -> String.valueOf(r.get("full_name")))
                                .map(n -> n.toLowerCase(Locale.ROOT))
                                .collect(Collectors.toSet());
                    } catch (GithubException e) {
                        if (e.getStatus() == 401) {
                            // The user revoked the OAuth grant on GitHub (or the token
                            // expired) — drop the dead connection so the UI asks for
                            // authorization again instead of failing forever.
                            // Derived deleteBy methods need an explicit tx (not covered
                            // by Spring Data's implicit transactions) — use a
                            // TransactionTemplate so this works even via self-invocation.
                            transactionTemplate.executeWithoutResult(status ->
                                    connectionRepository.deleteByUserId(user.getId()));
                            accessCache.invalidate(user.getId());
                            throw new GithubException(
                                    "Your GitHub connection was revoked - connect your GitHub account again", 401);
                        }
                        throw e;
                    }
                })
                .orElse(Set.of());
        accessCache.put(user.getId(), names);
        return names;
    }

    /** Whether the user can see the given repo (case-insensitive). */
    public boolean canAccess(User user, String repoFullName) {
        if (repoFullName == null || repoFullName.isBlank()) {
            return false;
        }
        return accessibleRepos(user).contains(repoFullName.trim().toLowerCase(Locale.ROOT));
    }

    /** Invalidates the cached access set (called after (re-)connect). */
    public void invalidate(Long userId) {
        accessCache.invalidate(userId);
    }
}
