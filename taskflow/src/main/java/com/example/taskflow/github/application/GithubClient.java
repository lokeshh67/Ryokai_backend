package com.example.taskflow.github.application;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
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

    private static final String API_BASE = "https://api.github.com";

    private final RestClient restClient;
    private final GithubAppJwtService appJwtService;

    private record CachedToken(String token, long expiresAtEpochSeconds) {}

    private final Cache<Long, CachedToken> tokenCache =
            Caffeine.newBuilder().expireAfterWrite(Duration.ofMinutes(50)).maximumSize(500).build();

    public GithubClient(GithubAppJwtService appJwtService) {
        this.appJwtService = appJwtService;
        this.restClient = RestClient.builder().build();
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
     * All other API errors are wrapped in a {@link GithubException} carrying
     * GitHub's own message instead of a bare 500.
     */
    private <T> T withInstallationToken(Long installationId, Function<String, T> call) {
        try {
            return call.apply(installationToken(installationId));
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
        }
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
}
