package com.example.taskflow.identity.oauth.application;

import java.util.Optional;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * OAuth provider configuration, bound from {@code app.oauth.*}.
 *
 * <p>Example:
 *
 * <pre>
 * app:
 *   oauth:
 *     backend-url: ${BACKEND_BASE_URL:http://localhost:8080}
 *     google:
 *       client-id: ${GOOGLE_CLIENT_ID:}
 *       client-secret: ${GOOGLE_CLIENT_SECRET:}
 *     github:
 *       client-id: ${GITHUB_CLIENT_ID:}
 *       client-secret: ${GITHUB_CLIENT_SECRET:}
 * </pre>
 */
@ConfigurationProperties(prefix = "app.oauth")
public record OAuthProperties(ProviderConfig google, ProviderConfig github) {

    public record ProviderConfig(String clientId, String clientSecret, String redirectUri) {

        public boolean isConfigured() {
            return clientId != null
                    && !clientId.isBlank()
                    && clientSecret != null
                    && !clientSecret.isBlank();
        }
    }

    public Optional<ProviderConfig> configFor(OAuthProvider provider) {
        return switch (provider) {
            case GOOGLE -> Optional.ofNullable(google);
            case GITHUB -> Optional.ofNullable(github);
        };
    }
}
