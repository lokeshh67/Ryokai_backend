package com.example.taskflow.identity.oauth.application;

import com.example.taskflow.identity.dto.JwtResponseDTO;

public interface OAuthService {

    /** Enabled state per provider (true only when client credentials are configured). */
    java.util.Map<String, Boolean> providerConfig();

    /** Builds the provider authorization URL for a new login attempt (state + PKCE issued). */
    String start(OAuthProvider provider);

    /**
     * Completes the authorization-code flow: validates state, exchanges the code, fetches the
     * provider profile, finds/creates the local user, and issues the same JWT pair as password
     * login.
     */
    JwtResponseDTO complete(OAuthProvider provider, String code, String state, String deviceInfo, String ip);
}
