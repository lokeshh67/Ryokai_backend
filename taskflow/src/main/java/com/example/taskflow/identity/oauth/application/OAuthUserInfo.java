package com.example.taskflow.identity.oauth.application;

/**
 * Normalized external-identity profile returned by a provider after a successful
 * authorization-code exchange.
 *
 * @param providerUserId stable provider-side user id (Google {@code sub}, GitHub {@code id})
 * @param email verified email address, may be null (e.g. hidden GitHub email with no public one)
 * @param emailVerified whether the provider verified the email
 * @param name display name
 * @param avatarUrl profile picture URL
 * @param preferredUsername provider-native username (GitHub login, Google email prefix)
 */
public record OAuthUserInfo(
        String providerUserId,
        String email,
        boolean emailVerified,
        String name,
        String avatarUrl,
        String preferredUsername) {}
