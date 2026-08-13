package com.example.taskflow.github.application;

import java.util.Optional;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * GitHub App configuration, bound from {@code app.github.*}.
 *
 * <p>The private key is the PEM of the GitHub App (PKCS#1 or PKCS#8), provided either as
 * base64 (no header/footer) via {@code GITHUB_APP_PRIVATE_KEY} or as a file path via
 * {@code GITHUB_APP_PRIVATE_KEY_PATH}.
 */
@ConfigurationProperties(prefix = "app.github")
public record GithubProperties(
        Long appId,
        String privateKey,
        String privateKeyPath,
        String slug,
        String webhookSecret) {

    public boolean isAppConfigured() {
        return appId != null && (hasPrivateKey());
    }

    public boolean hasPrivateKey() {
        return (privateKey != null && !privateKey.isBlank())
                || (privateKeyPath != null && !privateKeyPath.isBlank());
    }

    public Optional<String> resolvePrivateKey() {
        if (privateKey != null && !privateKey.isBlank()) {
            return Optional.of(privateKey);
        }
        if (privateKeyPath != null && !privateKeyPath.isBlank()) {
            try {
                return Optional.of(java.nio.file.Files.readString(java.nio.file.Path.of(privateKeyPath)));
            } catch (Exception e) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }
}
