package com.example.taskflow.identity.oauth.application;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Single-use OAuth {@code state} storage with a 5-minute TTL.
 *
 * <p>The state parameter is the CSRF protection for the authorization-code flow: the
 * callback only proceeds if the returned state matches a value we issued for the same
 * provider moments earlier. For Google we additionally store the PKCE code verifier
 * here (single-use, tied to the same state entry).
 */
@Component
public class OAuthStateStore {

    private static final Duration TTL = Duration.ofMinutes(5);

    private record PendingState(String provider, String codeVerifier, long createdAt) {}

    private final SecureRandom secureRandom = new SecureRandom();

    private final Cache<String, PendingState> states =
            Caffeine.newBuilder().expireAfterWrite(TTL).maximumSize(10_000).build();

    /** Result of issuing a new state: the opaque state value plus the optional PKCE verifier. */
    public record IssuedState(String value, String codeVerifier) {}

    public IssuedState issue(String provider, boolean pkce) {
        String value = UUID.randomUUID().toString();
        String verifier = pkce ? generateCodeVerifier() : null;
        states.put(value, new PendingState(provider, verifier, System.currentTimeMillis()));
        return new IssuedState(value, verifier);
    }

    /**
     * Validates and consumes a state. Throws {@link OAuthException} if the state is unknown,
     * expired, already used, or was issued for a different provider. Returns the PKCE code
     * verifier (null when the provider does not use PKCE).
     */
    public String consume(String state, String provider) {
        if (state == null || state.isBlank()) {
            throw new OAuthException("Missing OAuth state parameter");
        }
        PendingState pending = states.getIfPresent(state);
        if (pending == null) {
            throw new OAuthException("Invalid or expired OAuth state");
        }
        if (!pending.provider().equals(provider)) {
            throw new OAuthException("OAuth state was issued for a different provider");
        }
        states.invalidate(state); // single use
        return pending.codeVerifier();
    }

    private String generateCodeVerifier() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
