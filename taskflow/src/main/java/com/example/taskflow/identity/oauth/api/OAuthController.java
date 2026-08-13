package com.example.taskflow.identity.oauth.api;

import com.example.taskflow.audit.application.SecurityAuditService;
import com.example.taskflow.github.application.GithubConnectService;
import com.example.taskflow.github.application.GithubException;
import com.example.taskflow.github.application.GithubUserAccessService;
import com.example.taskflow.identity.dto.JwtResponseDTO;
import com.example.taskflow.identity.oauth.application.OAuthException;
import com.example.taskflow.identity.oauth.application.OAuthProvider;
import com.example.taskflow.identity.oauth.application.OAuthService;
import com.example.taskflow.security.ClientIpResolver;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * OAuth 2.0 authorization-code endpoints for Google and GitHub.
 *
 * <p>{@code GET /api/v1/auth/oauth2/{provider}} starts the flow (302 to the provider).
 * The provider redirects back to {@code /api/v1/auth/oauth2/callback/{provider}}, which
 * validates state, exchanges the code, resolves the local user and finally 302-redirects
 * the browser to the frontend with the JWT pair in the URL fragment (never in query
 * params, never server-side logs).
 */
@RestController
@RequestMapping("/api/v1/auth/oauth2")
public class OAuthController {

    private static final Logger log = LoggerFactory.getLogger(OAuthController.class);

    private final OAuthService oauthService;
    private final SecurityAuditService securityAuditService;
    private final ClientIpResolver clientIpResolver;
    private final GithubConnectService githubConnectService;
    private final GithubUserAccessService githubUserAccessService;

    @Value("${app.frontend-url:http://localhost:5173}")
    private String frontendUrl;

    /** Per-IP bucket for the callback endpoint (the generic auth limiter excludes /oauth2/**). */
    private final Cache<String, Bucket> callbackBuckets =
            Caffeine.newBuilder()
                    .expireAfterAccess(15, TimeUnit.MINUTES)
                    .maximumSize(50_000)
                    .build();

    public OAuthController(
            OAuthService oauthService,
            SecurityAuditService securityAuditService,
            ClientIpResolver clientIpResolver,
            GithubConnectService githubConnectService,
            GithubUserAccessService githubUserAccessService) {
        this.oauthService = oauthService;
        this.securityAuditService = securityAuditService;
        this.clientIpResolver = clientIpResolver;
        this.githubConnectService = githubConnectService;
        this.githubUserAccessService = githubUserAccessService;
    }

    /** Lets the frontend hide sign-in buttons for providers that are not configured. */
    @GetMapping("/config")
    public ResponseEntity<Map<String, Boolean>> config() {
        return ResponseEntity.ok(oauthService.providerConfig());
    }

    /** Clean error for unconfigured/unknown providers instead of a raw 500. */
    @ExceptionHandler(OAuthException.class)
    public ResponseEntity<Map<String, String>> handleOAuthException(OAuthException e) {
        return ResponseEntity.badRequest()
                .body(Map.of("error", "oauth_error", "message", e.getMessage()));
    }

    /** Starts the flow: 302 to the provider's authorization page. */
    @GetMapping("/{provider}")
    public ResponseEntity<Void> start(@PathVariable String provider) {
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(oauthService.start(parseProvider(provider))))
                .build();
    }

    /** Provider redirect target. Never returns JSON — always redirects to the frontend. */
    @GetMapping("/callback/{provider}")
    public ResponseEntity<Void> callback(
            @PathVariable String provider,
            @RequestParam(value = "code", required = false) String code,
            @RequestParam(value = "state", required = false) String state,
            @RequestParam(value = "error", required = false) String error,
            HttpServletRequest httpRequest) {
        String ip = clientIpResolver.extractClientIp(httpRequest);
        String deviceInfo = httpRequest.getHeader("User-Agent");

        Bucket bucket = callbackBuckets.get(ip, k -> createCallbackBucket());
        if (!bucket.tryConsume(1)) {
            log.warn("OAuth callback rate limited for ip={} provider={}", ip, provider);
            return redirectToFrontend(Map.of("error", "rate_limited"));
        }

        if (error != null) {
            securityAuditService.record(
                    "OAUTH_LOGIN_FAILED", null, null, ip, deviceInfo, provider + ": " + error, false);
            return redirectToFrontend(Map.of("error", error));
        }
        if (code == null) {
            return redirectToFrontend(Map.of("error", "missing_code"));
        }

        try {
            OAuthProvider p = parseProvider(provider);
            // The GitHub connect flow routes through this (only) registered callback;
            // connect states are disambiguated here before the login flow sees them.
            if (p == OAuthProvider.GITHUB && githubConnectService.isPending(state)) {
                return completeGithubConnect(code, state);
            }
            JwtResponseDTO response = oauthService.complete(p, code, state, deviceInfo, ip);
            return redirectToFrontend(Map.of(
                    "access_token", response.accessToken(),
                    "refresh_token", response.refreshToken(),
                    "expires_in", String.valueOf(response.expiresIn()),
                    "refresh_expires_in", String.valueOf(response.refreshExpiresIn())));
        } catch (OAuthException e) {
            securityAuditService.record(
                    "OAUTH_LOGIN_FAILED", null, null, ip, deviceInfo, provider + ": " + e.getMessage(), false);
            log.warn("OAuth callback failed: provider={} reason={}", provider, e.getMessage());
            // Single-use state replayed/expired is the common GitHub failure — give the
            // frontend a precise code so it can show a recovery screen instead of a dead end.
            String msg = e.getMessage() == null ? "" : e.getMessage();
            boolean stateIssue = msg.contains("state");
            return redirectToFrontend(Map.of("error", stateIssue ? "oauth_state_expired" : "authentication_failed"));
        } catch (Exception e) {
            log.error("Unexpected OAuth callback failure for provider={}", provider, e);
            return redirectToFrontend(Map.of("error", "server_error"));
        }
    }

    /** Completes a GitHub CONNECT callback (routed through the login callback URL). */
    private ResponseEntity<Void> completeGithubConnect(String code, String state) {
        try {
            java.util.Map<String, Object> result = githubConnectService.completeConnect(code, state);
            Object userId = result.get("userId");
            if (userId instanceof Number n) {
                githubUserAccessService.invalidate(n.longValue());
            }
            String query = "connected=1&login="
                    + URLEncoder.encode(String.valueOf(result.get("githubLogin")), StandardCharsets.UTF_8);
            return ResponseEntity.status(HttpStatus.FOUND)
                    .location(URI.create(frontendUrl + "/app/github?" + query))
                    .build();
        } catch (GithubException e) {
            String msg = e.getMessage() == null ? "unknown" : e.getMessage();
            String query = "connected=0&error=" + URLEncoder.encode(msg, StandardCharsets.UTF_8);
            return ResponseEntity.status(HttpStatus.FOUND)
                    .location(URI.create(frontendUrl + "/app/github?" + query))
                    .build();
        }
    }

    private OAuthProvider parseProvider(String raw) {
        try {
            return OAuthProvider.valueOf(raw.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new OAuthException("Unsupported OAuth provider: " + raw);
        }
    }

    private Bucket createCallbackBucket() {
        Bandwidth limit =
                Bandwidth.builder().capacity(30).refillGreedy(30, Duration.ofMinutes(15)).build();
        return Bucket.builder().addLimit(limit).build();
    }

    /**
     * Success → fragment ({@code #access_token=...}) so tokens never hit server logs or the
     * Referer chain; failure → query param ({@code ?error=...}).
     */
    private ResponseEntity<Void> redirectToFrontend(Map<String, String> params) {
        boolean isError = params.containsKey("error");
        String encoded = params.entrySet().stream()
                .map(e -> e.getKey()
                        + "="
                        + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        String url = frontendUrl + "/oauth/callback" + (isError ? "?" : "#") + encoded;
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(url)).build();
    }
}
