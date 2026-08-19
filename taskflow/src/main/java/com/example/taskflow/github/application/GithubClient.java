package com.example.taskflow.github.application;

import com.example.taskflow.github.dto.GithubContentItemDTO;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * GitHub REST API access on behalf of the app. All calls use short-lived installation
 * access tokens minted from the app JWT (cached until ~1 minute before expiry).
 *
 * <p>Token lifecycle safety: GitHub revokes outstanding installation tokens when the
 * app's settings change (permissions, repository selection, â€¦). When an API call is
 * rejected with 401/403 the cached token is evicted and the call retried once with a
 * freshly minted token, so a reconfiguration never leaves the app stuck on a dead
 * token for the rest of the cache window.
 */
@Component
public class GithubClient {

    private static final Logger log = LoggerFactory.getLogger(GithubClient.class);
    private static final String API_BASE = "https://api.github.com";

    private final RestClient restClient;
    private final GithubAppJwtService appJwtService;

    private record CachedToken(String token, long expiresAtEpochSeconds) {}

    private final Cache<Long, CachedToken> tokenCache =
            Caffeine.newBuilder().expireAfterWrite(Duration.ofMinutes(50)).maximumSize(500).build();

    public GithubClient(GithubAppJwtService appJwtService) {
        this.appJwtService = appJwtService;
        // Bound the HTTP client: without timeouts a slow or unreachable
        // api.github.com hangs the backend request indefinitely, which the frontend
        // then reports as a generic timeout. Fail fast so failures surface as an
        // actionable GithubException instead.
        org.springframework.http.client.SimpleClientHttpRequestFactory factory =
                new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(java.time.Duration.ofSeconds(10));
        factory.setReadTimeout(java.time.Duration.ofSeconds(15));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    /** Installation access token (1-hour lifetime, cached). Never exposed to the frontend. */
    public String installationToken(Long installationId) {
        CachedToken cached = tokenCache.getIfPresent(installationId);
        long now = System.currentTimeMillis() / 1000;
        if (cached != null && cached.expiresAtEpochSeconds() > now + 60) {
            return cached.token();
        }
        String appJwt = appJwtService.createAppJwt();
        Map<String, Object> body;
        try {
            body = restClient.post()
                    .uri(API_BASE + "/app/installations/{id}/access_tokens", installationId)
                    .header("Authorization", "Bearer " + appJwt)
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "Ryokai")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body("{}")
                    .retrieve()
                    .body(Map.class);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 404) {
                // GitHub hides deleted installations behind 404 â€” this is the "app was
                // uninstalled" signal. Surface it as a clear, actionable message.
                throw new GithubException(
                        "The GitHub App is not installed on your GitHub account - reinstall it from the hub");
            }
            throw appJwtFailure(e);
        } catch (RestClientException e) {
            throw new GithubException("Could not reach GitHub: " + rootMessage(e));
        }

        String token = body != null ? (String) body.get("token") : null;
        if (token == null) {
            throw new GithubException("GitHub did not return an installation token");
        }
        long expires = body.get("expires_at") instanceof String s
                ? InstantSeconds.parse(s)
                : now + 60 * 60;
        tokenCache.put(installationId, new CachedToken(token, expires));
        return token;
    }

    /**
     * Runs an installation-token call with self-healing: a 401/403 (revoked or
     * expired token) evicts the cache, mints a fresh token and retries exactly once.
     * EVERY failure is wrapped in a {@link GithubException} carrying GitHub's own
     * message (or the transport error) so the UI never sees a masked 500.
     */
    private <T> T withInstallationToken(Long installationId, Function<String, T> call) {
        try {
            return call.apply(installationToken(installationId));
        } catch (GithubException e) {
            throw e;
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            if (status == 401 || status == 403) {
                tokenCache.invalidate(installationId);
                try {
                    return call.apply(installationToken(installationId));
                } catch (RestClientResponseException e2) {
                    throw new GithubException(githubErrorMessage(e2));
                }
            }
            throw new GithubException(githubErrorMessage(e), e.getStatusCode().value());
        } catch (RestClientException e) {
            // Transport-level failures (timeouts, resets, DNS) are not HTTP responses -
            // surface the root cause instead of a generic 500.
            throw new GithubException("Could not reach GitHub: " + rootMessage(e));
        }
    }

    private static String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        String msg = t.getMessage();
        return msg == null || msg.isBlank() ? e.getClass().getSimpleName() : msg;
    }

    private static String githubErrorMessage(RestClientResponseException e) {
        String detail = null;
        try {
            String body = e.getResponseBodyAsString();
            if (body != null && body.contains("\"message\"")) {
                detail = body.replaceAll("(?s).*\"message\"\\s*:\\s*\"([^\"]*)\".*", "$1");
            }
        } catch (Exception ignored) {
            // fall through to status-only message
        }
        return "GitHub API " + e.getStatusCode().value()
                + (detail != null && !detail.isBlank() ? ": " + detail : " â€” request rejected by GitHub");
    }

    public List<Map<String, Object>> listAppInstallations() {
        String appJwt = appJwtService.createAppJwt();
        try {
            List<Map<String, Object>> list = restClient.get()
                    .uri(API_BASE + "/app/installations")
                    .header("Authorization", "Bearer " + appJwt)
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "Ryokai")
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            return list != null ? list : List.of();
        } catch (RestClientResponseException e) {
            throw appJwtFailure(e);
        } catch (RestClientException e) {
            throw new GithubException("Could not reach GitHub: " + rootMessage(e));
        }
    }

    /**
     * Wraps a failure of an app-JWT authenticated call (minting installation tokens,
     * listing installations). GitHub answers 401 with "A JSON web token could not be
     * decoded" when the app credentials don't match - a backend configuration issue,
     * NOT a revoked user OAuth grant. Tag it distinctly so the UI explains how to fix
     * it instead of routing the user into the OAuth connect loop.
     */
    private GithubException appJwtFailure(RestClientResponseException e) {
        String raw = githubErrorMessage(e);
        if (raw.toLowerCase().contains("json web token") || raw.toLowerCase().contains("jwt")) {
            return new GithubException(
                    "GitHub App credentials are invalid - check GITHUB_APP_ID and GITHUB_APP_PRIVATE_KEY "
                            + "in the backend configuration (they must belong to the same app)",
                    401, "github_app_config_invalid");
        }
        return new GithubException(raw, e.getStatusCode().value());
    }

    /** Repositories the installation can access â€” full paginated walk (per_page=100). */
    public List<Map<String, Object>> listInstallationRepositories(Long installationId) {
        return withInstallationToken(installationId, token -> {
            List<Map<String, Object>> all = new ArrayList<>();
            int page = 1;
            while (true) {
                Map<String, Object> body = restClient.get()
                        .uri(API_BASE + "/installation/repositories?per_page=100&page={page}", page)
                        .header("Authorization", "Bearer " + token)
                        .header("Accept", "application/vnd.github+json")
                        .header("X-GitHub-Api-Version", "2022-11-28")
                        .header("User-Agent", "Ryokai")
                        .retrieve()
                        .body(Map.class);
                List<Map<String, Object>> batch = body != null && body.get("repositories") instanceof List<?> list
                        ? (List<Map<String, Object>>) (List<?>) list
                        : List.of();
                all.addAll(batch);
                if (batch.size() < 100) {
                    break; // last page (GitHub caps per_page at 100)
                }
                page++;
            }
            return all;
        });
    }

    public List<Map<String, Object>> listPullRequests(Long installationId, String owner, String repo) {
        return withInstallationToken(installationId, token ->
                restClient.get()
                        .uri(API_BASE + "/repos/{owner}/{repo}/pulls?state=all&per_page=50", owner, repo)
                        .header("Authorization", "Bearer " + token)
                        .header("Accept", "application/vnd.github+json")
                        .header("X-GitHub-Api-Version", "2022-11-28")
                        .header("User-Agent", "Ryokai")
                        .retrieve()
                        .body(new ParameterizedTypeReference<>() {}));
    }

    public List<Map<String, Object>> listCommits(Long installationId, String owner, String repo, String branch) {
        return withInstallationToken(installationId, token -> {
            String uri = branch != null && !branch.isBlank()
                    ? API_BASE + "/repos/{owner}/{repo}/commits?per_page=50&sha=" + branch
                    : API_BASE + "/repos/{owner}/{repo}/commits?per_page=50";
            return restClient.get()
                    .uri(uri, owner, repo)
                    .header("Authorization", "Bearer " + token)
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "Ryokai")
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
        });
    }

    public Map<String, Object> getPullRequest(Long installationId, String owner, String repo, int number) {
        return withInstallationToken(installationId, token ->
                restClient.get()
                        .uri(API_BASE + "/repos/{owner}/{repo}/pulls/{number}", owner, repo, number)
                        .header("Authorization", "Bearer " + token)
                        .header("Accept", "application/vnd.github+json")
                        .header("X-GitHub-Api-Version", "2022-11-28")
                        .header("User-Agent", "Ryokai")
                        .retrieve()
                        .body(Map.class));
    }

    /** Minimal ISO-8601 instant parser (avoids java.time parse surprises on GitHub's format). */
    private static final class InstantSeconds {
        static long parse(String iso) {
            try {
                return java.time.Instant.parse(iso).getEpochSecond();
            } catch (Exception e) {
                return System.currentTimeMillis() / 1000 + 60 * 60;
            }
        }
    }

    // ------------------------------------------------------------------
    // GitHub App OAuth (per-user "Connect GitHub account" â€” Linear-style)
    // ------------------------------------------------------------------

    /** Exchanges an authorization code for a user access token (GitHub App OAuth). */
    public Map<String, Object> exchangeOauthToken(String code, String clientId, String clientSecret) {
        try {
            return restClient.post()
                    .uri("https://github.com/login/oauth/access_token")
                    .header("Accept", "application/json")
                    .header("User-Agent", "Ryokai")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "client_id", clientId,
                            "client_secret", clientSecret,
                            "code", code))
                    .retrieve()
                    .body(Map.class);
        } catch (RestClientResponseException e) {
            throw new GithubException(githubErrorMessage(e), e.getStatusCode().value());
        }
    }

    /**
     * Adds a collaborator to a repo (owner or admin required; GitHub emails the
     * invite to the collaborator's GitHub address). Requires the GitHub App's
     * fine-grained "Administration: write" permission. Idempotent on GitHub:
     * re-inviting an existing collaborator is a no-op (204).
     */
    public void addCollaborator(Long installationId, String owner, String repo, String username) {
        withInstallationToken(installationId, token -> {
            restClient.put()
                    .uri(API_BASE + "/repos/{owner}/{repo}/collaborators/{username}", owner, repo, username)
                    .header("Authorization", "Bearer " + token)
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "Ryokai")
                    .retrieve()
                    .toBodilessEntity();
            return token;
        });
    }

    /** Returns true when {@code username} is already a collaborator on the repo (204), false when not (404). */
    public boolean checkCollaborator(Long installationId, String owner, String repo, String username) {
        return withInstallationToken(installationId, token -> {
            try {
                restClient.get()
                        .uri(API_BASE + "/repos/{owner}/{repo}/collaborators/{username}", owner, repo, username)
                        .header("Authorization", "Bearer " + token)
                        .header("Accept", "application/vnd.github+json")
                        .header("X-GitHub-Api-Version", "2022-11-28")
                        .header("User-Agent", "Ryokai")
                        .retrieve()
                        .toBodilessEntity();
                return true;
            } catch (RestClientResponseException e) {
                if (e.getStatusCode().value() == 404) {
                    return false;
                }
                throw new GithubException(githubErrorMessage(e), e.getStatusCode().value());
            }
        });
    }

    /** Removes a collaborator from a repo (owner/admin only). 404 (already removed) is treated as success. */
    public void removeCollaborator(Long installationId, String owner, String repo, String username) {
        withInstallationToken(installationId, token -> {
            try {
                restClient.delete()
                        .uri(API_BASE + "/repos/{owner}/{repo}/collaborators/{username}", owner, repo, username)
                        .header("Authorization", "Bearer " + token)
                        .header("Accept", "application/vnd.github+json")
                        .header("X-GitHub-Api-Version", "2022-11-28")
                        .header("User-Agent", "Ryokai")
                        .retrieve()
                        .toBodilessEntity();
                return token;
            } catch (RestClientResponseException e) {
                if (e.getStatusCode().value() == 404) {
                    log.info("Collaborator {} already absent from {} (remove is a no-op)", username, owner + "/" + repo);
                    return token;
                }
                throw new GithubException(githubErrorMessage(e), e.getStatusCode().value());
            }
        });
    }

    /** Fetches one repo's metadata (including permissions) as the installation. */
    public Map<String, Object> getRepository(Long installationId, String owner, String repo) {
        return withInstallationToken(installationId, token ->
                restClient.get()
                        .uri(API_BASE + "/repos/{owner}/{repo}", owner, repo)
                        .header("Authorization", "Bearer " + token)
                        .header("Accept", "application/vnd.github+json")
                        .header("X-GitHub-Api-Version", "2022-11-28")
                        .header("User-Agent", "Ryokai")
                        .retrieve()
                        .body(Map.class));
    }

    /** The authenticated GitHub user for a user OAuth token. */
    public Map<String, Object> fetchUser(String accessToken) {
        try {
            return restClient.get()
                    .uri(API_BASE + "/user")
                    .header("Authorization", "Bearer " + accessToken)
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "Ryokai")
                    .retrieve()
                    .body(Map.class);
        } catch (RestClientResponseException e) {
            throw new GithubException(githubErrorMessage(e), e.getStatusCode().value());
        }
    }

    /**
     * Repositories the user's OAuth token can access (owner + collaborator) â€” the
     * per-user visibility gate. Full paginated walk (per_page=100).
     * NOTE: /user/repos returns a JSON ARRAY (unlike /installation/repositories
     * which returns {"repositories": [...]}) â€” deserialize as a list.
     */
    public List<Map<String, Object>> listUserRepos(String accessToken) {
        List<Map<String, Object>> all = new ArrayList<>();
        int page = 1;
        while (true) {
            List<Map<String, Object>> batch;
            try {
                batch = restClient.get()
                        .uri(API_BASE + "/user/repos?per_page=100&page={page}&affiliation=owner,collaborator&visibility=all", page)
                        .header("Authorization", "Bearer " + accessToken)
                        .header("Accept", "application/vnd.github+json")
                        .header("X-GitHub-Api-Version", "2022-11-28")
                        .header("User-Agent", "Ryokai")
                        .retrieve()
                        .body(new ParameterizedTypeReference<List<Map<String, Object>>>() {});
            } catch (RestClientResponseException e) {
                throw new GithubException(githubErrorMessage(e), e.getStatusCode().value());
            } catch (RestClientException e) {
                throw new GithubException("Could not reach GitHub: " + rootMessage(e));
            }
            if (batch == null || batch.isEmpty()) {
                break;
            }
            all.addAll(batch);
            if (batch.size() < 100) {
                break;
            }
            page++;
        }
        return all;
    }

    /**
     * Read-only directory listing of a repository (Contents API). The app install
     * token needs Contents:read, which the fine-grained install grants on the
     * connected repos. Only metadata is returned - never file contents - so
     * browsing a tree stays cheap even for large repositories.
     */
    public List<GithubContentItemDTO> getContents(Long installationId, String owner, String repo, String path) {
        return withInstallationToken(installationId, token -> {
            String uri = API_BASE + "/repos/" + owner + "/" + repo + "/contents"
                    + (path != null && !path.isBlank() ? "/" + path : "");
            List<Map<String, Object>> entries = restClient.get()
                    .uri(uri)
                    .header("Authorization", "Bearer " + token)
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "Ryokai")
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<Map<String, Object>>>() {});
            if (entries == null) {
                return List.of();
            }
            return entries.stream()
                    .map(e -> new GithubContentItemDTO(
                            str(e.get("name")),
                            str(e.get("path")),
                            str(e.get("type")),
                            e.get("size") instanceof Number n ? n.longValue() : 0L))
                    .toList();
        });
    }

    private static String str(Object o) {
        return o instanceof String s ? s : null;
    }

    /**
     * Reads a single file (metadata + base64 content + sha) - required before any
     * edit, since the Contents write API demands the current sha.
     */
    public Map<String, Object> getFile(Long installationId, String owner, String repo, String path, String ref) {
        return withInstallationToken(installationId, token -> {
            String uri = API_BASE + "/repos/" + owner + "/" + repo + "/contents/" + path
                    + (ref != null && !ref.isBlank() ? "?ref=" + ref : "");
            return restClient.get()
                    .uri(uri)
                    .header("Authorization", "Bearer " + token)
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "Ryokai")
                    .retrieve()
                    .body(Map.class);
        });
    }

    /**
     * Writes a file via the Contents API (create or update). {@code sha} is the
     * current file sha from {@link #getFile} - required for updates. Returns the
     * GitHub commit response map.
     */
    public Map<String, Object> updateFile(Long installationId, String owner, String repo, String path,
                                          String message, String contentBase64, String branch, String sha) {
        return withInstallationToken(installationId, token -> {
            Map<String, Object> body = new java.util.LinkedHashMap<>();
            body.put("message", message);
            body.put("content", contentBase64);
            body.put("branch", branch);
            if (sha != null && !sha.isBlank()) {
                body.put("sha", sha);
            }
            return restClient.put()
                    .uri(API_BASE + "/repos/" + owner + "/" + repo + "/contents/" + path)
                    .header("Authorization", "Bearer " + token)
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "Ryokai")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(Map.class);
        });
    }

    /** Creates a branch from an existing ref (default: the repo's default branch). */
    public Map<String, Object> createBranch(Long installationId, String owner, String repo,
                                            String newBranch, String baseBranch) {
        return withInstallationToken(installationId, token -> {
            Map<String, Object> base = restClient.get()
                    .uri(API_BASE + "/repos/" + owner + "/" + repo + "/git/ref/heads/" + baseBranch)
                    .header("Authorization", "Bearer " + token)
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "Ryokai")
                    .retrieve()
                    .body(Map.class);
            String sha = base != null && base.get("object") instanceof Map<?, ?> obj
                    ? (String) obj.get("sha") : null;
            if (sha == null) {
                throw new GithubException("Could not resolve the base branch " + baseBranch);
            }
            Map<String, Object> body = new java.util.LinkedHashMap<>();
            body.put("ref", "refs/heads/" + newBranch);
            body.put("sha", sha);
            return restClient.post()
                    .uri(API_BASE + "/repos/" + owner + "/" + repo + "/git/refs")
                    .header("Authorization", "Bearer " + token)
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "Ryokai")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(Map.class);
        });
    }

    /** Opens a pull request. Returns GitHub's PR object map. */
    public Map<String, Object> openPullRequest(Long installationId, String owner, String repo,
                                               String title, String body, String head, String base) {
        return withInstallationToken(installationId, token -> {
            Map<String, Object> payload = new java.util.LinkedHashMap<>();
            payload.put("title", title);
            payload.put("head", head);
            payload.put("base", base);
            if (body != null && !body.isBlank()) {
                payload.put("body", body);
            }
            return restClient.post()
                    .uri(API_BASE + "/repos/" + owner + "/" + repo + "/pulls")
                    .header("Authorization", "Bearer " + token)
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "Ryokai")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(Map.class);
        });
    }
}
