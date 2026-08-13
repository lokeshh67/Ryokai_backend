package com.example.taskflow.github.application;

import com.example.taskflow.github.domain.GithubUserConnection;
import com.example.taskflow.github.infrastructure.persistence.GithubUserConnectionRepository;
import com.example.taskflow.identity.oauth.application.OAuthProperties;
import java.security.SecureRandom;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Per-user GitHub connection — the Linear-style "Connect your GitHub account" flow.
 *
 * <p>The GitHub App is installed once per workspace (global), but every Ryokai user
 * must separately authorize their own GitHub identity via OAuth. The flow:
 *
 * <ol>
 *   <li>{@link #startConnect(long)} issues a single-use state bound to the Ryokai user
 *       and returns the GitHub authorize URL;</li>
 *   <li>the user approves on GitHub; the browser hits the callback with {@code code};</li>
 *   <li>{@link #completeConnect(String, String)} validates the state, exchanges the code
 *       for a user token, resolves the GitHub identity and upserts the connection.</li>
 * </ol>
 *
 * <p>The user access token is stored server-side only (never returned to the frontend)
 * and gates every GitHub surface (repos / PRs / commits / project links) for that user.
 */
@Service
public class GithubConnectService {

    private static final Duration STATE_TTL = Duration.ofMinutes(5);

    private final GithubClient githubClient;
    private final GithubUserConnectionRepository connectionRepository;
    private final OAuthProperties oauthProperties;

    /** state -> ryokai userId (single use, 5 min TTL). */
    private final com.github.benmanes.caffeine.cache.Cache<String, Long> pendingStates =
            com.github.benmanes.caffeine.cache.Caffeine.newBuilder()
                    .expireAfterWrite(STATE_TTL)
                    .maximumSize(10_000)
                    .build();

    @Value("${app.oauth.backend-url:http://localhost:8080}")
    private String backendUrl;

    public GithubConnectService(
            GithubClient githubClient,
            GithubUserConnectionRepository connectionRepository,
            OAuthProperties oauthProperties) {
        this.githubClient = githubClient;
        this.connectionRepository = connectionRepository;
        this.oauthProperties = oauthProperties;
    }

    /** Builds the GitHub OAuth authorize URL for the current user (fresh state, repo scope). */
    public String startConnect(Long userId) {
        OAuthProperties.ProviderConfig github = oauthProperties.configFor(
                        com.example.taskflow.identity.oauth.application.OAuthProvider.GITHUB)
                .orElseThrow(() -> new GithubException("GitHub OAuth is not configured"));
        String state = UUID.randomUUID().toString();
        pendingStates.put(state, userId);
        // IMPORTANT: route through the LOGIN callback — it is the only callback URL
        // registered on the GitHub App. GitHub rejects unregistered redirect_uris
        // ("redirect_uri is not associated with this application"), so the connect
        // flow is disambiguated server-side by state prefix at that callback.
        String redirectUri = backendUrl + "/api/v1/auth/oauth2/callback/github";
        return "https://github.com/login/oauth/authorize"
                + "?client_id=" + github.clientId()
                + "&redirect_uri=" + URLEncoder.encode(redirectUri, StandardCharsets.UTF_8)
                + "&scope=" + "repo%20read:user"
                + "&state=" + state;
    }

    /**
     * Completes the connect flow: validates the state, exchanges the code for a user
     * token, resolves the GitHub identity and upserts the user's connection row.
     */
    @Transactional
    public Map<String, Object> completeConnect(String code, String state) {
        if (state == null || state.isBlank()) {
            throw new GithubException("Missing OAuth state parameter");
        }
        Long userId = pendingStates.getIfPresent(state);
        if (userId == null) {
            throw new GithubException("Invalid or expired OAuth state - please try connecting again");
        }
        pendingStates.invalidate(state); // single use

        OAuthProperties.ProviderConfig github = oauthProperties.configFor(
                        com.example.taskflow.identity.oauth.application.OAuthProvider.GITHUB)
                .orElseThrow(() -> new GithubException("GitHub OAuth is not configured"));

        Map<String, Object> tokenBody = githubClient.exchangeOauthToken(code, github.clientId(), github.clientSecret());
        String token = tokenBody.get("access_token") instanceof String s ? s : null;
        if (token == null || token.isBlank()) {
            throw new GithubException("GitHub did not return an access token: "
                    + String.valueOf(tokenBody.get("error_description") != null
                            ? tokenBody.get("error_description") : tokenBody));
        }

        Map<String, Object> user = githubClient.fetchUser(token);
        long githubUserId = user.get("id") instanceof Number n ? n.longValue()
                : Long.parseLong(String.valueOf(user.get("id")));
        String login = String.valueOf(user.get("login"));

        // One connection per user; if the GitHub account was previously connected to
        // another Ryokai user, that binding is replaced (re-connect wins).
        connectionRepository.findByUserId(userId).ifPresent(c -> connectionRepository.delete(c));
        connectionRepository.findByGithubUserId(githubUserId).ifPresent(c -> connectionRepository.delete(c));
        connectionRepository.flush();

        GithubUserConnection connection = new GithubUserConnection();
        connection.setUserId(userId);
        connection.setGithubUserId(githubUserId);
        connection.setGithubLogin(login);
        connection.setAccessToken(token);
        connection.setTokenScope(tokenBody.get("scope") instanceof String s ? s : null);
        connectionRepository.save(connection);

        return Map.of(
                "userId", userId,
                "githubLogin", login,
                "githubUserId", githubUserId);
    }

    /**
     * Peek (no consume): whether this state belongs to a pending CONNECT flow.
     * The login callback uses this to route connect callbacks before falling back
     * to the login flow. Single-use semantics stay enforced by {@code completeConnect}.
     */
    public boolean isPending(String state) {
        return state != null && pendingStates.getIfPresent(state) != null;
    }

    /** Opaque random helper kept for symmetry with the login flow's PKCE (unused today). */
    static String randomToken() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
