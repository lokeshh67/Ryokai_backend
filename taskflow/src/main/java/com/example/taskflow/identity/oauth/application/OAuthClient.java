package com.example.taskflow.identity.oauth.application;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * Raw HTTP plumbing for the OAuth 2.0 authorization-code flow against Google and GitHub.
 * All provider endpoints are hit server-side; provider tokens never leave the backend.
 *
 * <p>GitHub login uses the same endpoints whether the client is a classic GitHub OAuth App
 * or a GitHub App (user-to-server flow), so the upcoming GitHub App module can reuse this
 * class unchanged for login.
 */
@Component
public class OAuthClient {

    private final RestClient restClient;

    public OAuthClient() {
        this.restClient = RestClient.builder().build();
    }

    public String buildAuthorizationUrl(
            OAuthProvider provider,
            OAuthProperties.ProviderConfig config,
            String redirectUri,
            String state,
            String codeVerifier) {
        return switch (provider) {
            case GOOGLE -> buildGoogleAuthorizationUrl(config, redirectUri, state, codeVerifier);
            case GITHUB -> buildGitHubAuthorizationUrl(config, redirectUri, state);
        };
    }

    public Map<String, Object> exchangeCode(
            OAuthProvider provider,
            OAuthProperties.ProviderConfig config,
            String redirectUri,
            String code,
            String codeVerifier) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("client_id", config.clientId());
        form.add("client_secret", config.clientSecret());
        form.add("code", code);
        form.add("redirect_uri", redirectUri);
        if (codeVerifier != null) {
            form.add("code_verifier", codeVerifier);
        }

        String tokenUrl =
                switch (provider) {
                    case GOOGLE -> "https://oauth2.googleapis.com/token";
                    case GITHUB -> "https://github.com/login/oauth/access_token";
                };

        return restClient
                .post()
                .uri(tokenUrl)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .accept(MediaType.APPLICATION_JSON)
                .body(form)
                .retrieve()
                .body(Map.class);
    }

    public Map<String, Object> fetchUserInfo(OAuthProvider provider, String accessToken) {
        String url =
                switch (provider) {
                    case GOOGLE -> "https://www.googleapis.com/oauth2/v3/userinfo";
                    case GITHUB -> "https://api.github.com/user";
                };

        RestClient.RequestHeadersSpec<?> spec =
                restClient.get().uri(url).header("Authorization", "Bearer " + accessToken);
        if (provider == OAuthProvider.GITHUB) {
            spec = spec
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "Ryokai");
        }
        return spec.retrieve().body(Map.class);
    }

    /** GitHub only: full email list (login emails are often hidden from the user profile). */
    public List<Map<String, Object>> fetchGitHubEmails(String accessToken) {
        return restClient
                .get()
                .uri("https://api.github.com/user/emails")
                .header("Authorization", "Bearer " + accessToken)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "Ryokai")
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    /** SHA-256 PKCE code challenge (S256) for Google. */
    public String pkceCodeChallenge(String codeVerifier) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(codeVerifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private String buildGoogleAuthorizationUrl(
            OAuthProperties.ProviderConfig config, String redirectUri, String state, String codeVerifier) {
        return "https://accounts.google.com/o/oauth2/v2/auth"
                + "?client_id=" + enc(config.clientId())
                + "&redirect_uri=" + enc(redirectUri)
                + "&response_type=code"
                + "&scope=" + enc("openid email profile")
                + "&state=" + enc(state)
                + "&code_challenge=" + enc(pkceCodeChallenge(codeVerifier))
                + "&code_challenge_method=S256"
                + "&prompt=select_account";
    }

    private String buildGitHubAuthorizationUrl(
            OAuthProperties.ProviderConfig config, String redirectUri, String state) {
        return "https://github.com/login/oauth/authorize"
                + "?client_id=" + enc(config.clientId())
                + "&redirect_uri=" + enc(redirectUri)
                + "&scope=" + enc("read:user user:email")
                + "&state=" + enc(state);
    }

    private static String enc(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
