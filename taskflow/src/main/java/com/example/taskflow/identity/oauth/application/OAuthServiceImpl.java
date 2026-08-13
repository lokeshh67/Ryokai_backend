package com.example.taskflow.identity.oauth.application;

import com.example.taskflow.audit.application.SecurityAuditService;
import com.example.taskflow.identity.application.RefreshTokenService;
import com.example.taskflow.identity.dto.JwtResponseDTO;
import com.example.taskflow.identity.oauth.domain.OAuthAccount;
import com.example.taskflow.identity.oauth.infrastructure.persistence.OAuthAccountRepository;
import com.example.taskflow.security.jwt.JwtUtil;
import com.example.taskflow.user.domain.User;
import com.example.taskflow.user.dto.UserResponseDTO;
import com.example.taskflow.user.infrastructure.persistence.UserRepository;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OAuthServiceImpl implements OAuthService {

    private static final Logger log = LoggerFactory.getLogger(OAuthServiceImpl.class);

    private final OAuthProperties oauthProperties;
    private final OAuthStateStore stateStore;
    private final OAuthClient oauthClient;
    private final OAuthAccountRepository oauthAccountRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final RefreshTokenService refreshTokenService;
    private final SecurityAuditService securityAuditService;

    @Value("${app.oauth.backend-url:http://localhost:8080}")
    private String backendUrl;

    public OAuthServiceImpl(
            OAuthProperties oauthProperties,
            OAuthStateStore stateStore,
            OAuthClient oauthClient,
            OAuthAccountRepository oauthAccountRepository,
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtUtil jwtUtil,
            RefreshTokenService refreshTokenService,
            SecurityAuditService securityAuditService) {
        this.oauthProperties = oauthProperties;
        this.stateStore = stateStore;
        this.oauthClient = oauthClient;
        this.oauthAccountRepository = oauthAccountRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.refreshTokenService = refreshTokenService;
        this.securityAuditService = securityAuditService;
    }

    @Override
    public Map<String, Boolean> providerConfig() {
        Map<String, Boolean> config = new LinkedHashMap<>();
        for (OAuthProvider provider : OAuthProvider.values()) {
            config.put(
                    provider.name().toLowerCase(),
                    oauthProperties.configFor(provider).map(OAuthProperties.ProviderConfig::isConfigured)
                            .orElse(false));
        }
        return config;
    }

    @Override
    public String start(OAuthProvider provider) {
        OAuthProperties.ProviderConfig config = requireConfigured(provider);
        String redirectUri = resolveRedirectUri(provider, config);
        boolean pkce = provider == OAuthProvider.GOOGLE;
        OAuthStateStore.IssuedState issued = stateStore.issue(provider.name(), pkce);
        return oauthClient.buildAuthorizationUrl(provider, config, redirectUri, issued.value(), issued.codeVerifier());
    }

    @Override
    @Transactional
    public JwtResponseDTO complete(
            OAuthProvider provider, String code, String state, String deviceInfo, String ip) {
        OAuthProperties.ProviderConfig config = requireConfigured(provider);
        String redirectUri = resolveRedirectUri(provider, config);

        // Validates + consumes the state (CSRF protection) and returns the PKCE verifier if any.
        String codeVerifier = stateStore.consume(state, provider.name());

        Map<String, Object> tokenResponse =
                oauthClient.exchangeCode(provider, config, redirectUri, code, codeVerifier);
        String accessToken = (String) tokenResponse.get("access_token");
        if (accessToken == null) {
            String detail = String.valueOf(tokenResponse.getOrDefault(
                    "error_description", tokenResponse.getOrDefault("error", "Unknown OAuth error")));
            securityAuditService.record(
                    "OAUTH_LOGIN_FAILED", null, null, ip, deviceInfo, provider + ": " + detail, false);
            throw new OAuthException("Token exchange failed: " + detail);
        }

        OAuthUserInfo info =
                provider == OAuthProvider.GITHUB ? fetchGitHubUser(accessToken) : fetchGoogleUser(accessToken);

        User user = findOrCreateUser(provider, info);
        String tokenId = UUID.randomUUID().toString();
        String access = jwtUtil.generateAccessToken(user, tokenId);
        String refresh = refreshTokenService.createRefreshChain(user.getId(), deviceInfo, tokenId);

        securityAuditService.record(
                "OAUTH_LOGIN_SUCCESS", user.getId(), user.getUsername(), ip, deviceInfo, provider.name(), true);
        log.info("OAuth login success: provider={} userId={}", provider, user.getId());

        return new JwtResponseDTO(
                access,
                refresh,
                jwtUtil.getExpirationMs() / 1000,
                jwtUtil.getRefreshExpirationMs() / 1000,
                UserResponseDTO.from(user));
    }

    // ------------------------------------------------------------------
    // Provider profile mapping
    // ------------------------------------------------------------------

    private OAuthUserInfo fetchGoogleUser(String accessToken) {
        Map<String, Object> u = oauthClient.fetchUserInfo(OAuthProvider.GOOGLE, accessToken);
        String email = (String) u.get("email");
        return new OAuthUserInfo(
                String.valueOf(u.get("sub")),
                email,
                Boolean.TRUE.equals(u.get("email_verified")),
                (String) u.get("name"),
                (String) u.get("picture"),
                email != null ? email.split("@")[0] : null);
    }

    private OAuthUserInfo fetchGitHubUser(String accessToken) {
        Map<String, Object> u = oauthClient.fetchUserInfo(OAuthProvider.GITHUB, accessToken);
        String email = (String) u.get("email");
        boolean verified = email != null;
        if (email == null) {
            // GitHub hides the email on the profile when it is private; fall back to /user/emails.
            for (Map<String, Object> entry : oauthClient.fetchGitHubEmails(accessToken)) {
                if (Boolean.TRUE.equals(entry.get("primary"))
                        && Boolean.TRUE.equals(entry.get("verified"))) {
                    email = (String) entry.get("email");
                    verified = true;
                    break;
                }
            }
        }
        return new OAuthUserInfo(
                String.valueOf(u.get("id")),
                email,
                verified,
                (String) u.get("name"),
                (String) u.get("avatar_url"),
                (String) u.get("login"));
    }

    // ------------------------------------------------------------------
    // Local user resolution
    // ------------------------------------------------------------------

    private User findOrCreateUser(OAuthProvider provider, OAuthUserInfo info) {
        String providerName = provider.name();
        OAuthAccount existing =
                oauthAccountRepository
                        .findByProviderAndProviderUserId(providerName, info.providerUserId())
                        .orElse(null);
        if (existing != null) {
            return existing.getUser();
        }

        // Link to an existing local account when the provider-verified email matches.
        User user = (info.email() != null && info.emailVerified())
                ? userRepository.findByEmail(info.email()).orElse(null)
                : null;
        if (user == null) {
            user = createNewUser(info);
        }

        try {
            OAuthAccount account = new OAuthAccount();
            account.setProvider(providerName);
            account.setProviderUserId(info.providerUserId());
            account.setProviderEmail(info.email());
            account.setUser(user);
            oauthAccountRepository.save(account);
            return user;
        } catch (DataIntegrityViolationException e) {
            // Lost the race against a concurrent callback for the same external identity.
            return oauthAccountRepository
                    .findByProviderAndProviderUserId(providerName, info.providerUserId())
                    .orElseThrow(() -> new OAuthException("Could not link OAuth account", e))
                    .getUser();
        }
    }

    private User createNewUser(OAuthUserInfo info) {
        User user = new User();
        user.setUsername(generateUniqueUsername(info));
        // OAuth-only users get an unusable random password (no password login path).
        user.setPassword(passwordEncoder.encode(UUID.randomUUID().toString()));
        user.setEmail(info.email());
        user.setEmailVerified(info.emailVerified());
        user.setFullName(info.name());
        user.setAvatarUrl(info.avatarUrl());
        return userRepository.save(user);
    }

    private String generateUniqueUsername(OAuthUserInfo info) {
        String base = info.preferredUsername() != null
                ? info.preferredUsername()
                : info.email() != null ? info.email().split("@")[0] : "user";
        base = base.replaceAll("[^A-Za-z0-9._-]", "").toLowerCase();
        if (base.isBlank()) {
            base = "user";
        }
        // users.username is length 50; leave room for a numeric suffix.
        base = base.substring(0, Math.min(base.length(), 42));

        String candidate = base;
        int suffix = 1;
        while (userRepository.findByUsername(candidate).isPresent()) {
            candidate = base + (suffix++);
        }
        return candidate;
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private OAuthProperties.ProviderConfig requireConfigured(OAuthProvider provider) {
        return oauthProperties
                .configFor(provider)
                .filter(OAuthProperties.ProviderConfig::isConfigured)
                .orElseThrow(
                        () -> new OAuthException(provider + " OAuth is not configured (missing client credentials)"));
    }

    private String resolveRedirectUri(OAuthProvider provider, OAuthProperties.ProviderConfig config) {
        if (config.redirectUri() != null && !config.redirectUri().isBlank()) {
            return config.redirectUri();
        }
        return backendUrl + "/api/v1/auth/oauth2/callback/" + provider.name().toLowerCase();
    }
}
