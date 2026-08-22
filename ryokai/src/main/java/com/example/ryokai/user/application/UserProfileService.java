package com.example.ryokai.user.application;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.example.ryokai.user.domain.User;
import com.example.ryokai.identity.dto.ChangePasswordRequestDTO;
import com.example.ryokai.identity.dto.SessionDTO;
import com.example.ryokai.user.dto.UpdateProfileRequestDTO;
import com.example.ryokai.user.dto.UserResponseDTO;
import com.example.ryokai.identity.infrastructure.persistence.RefreshTokenRepository;
import com.example.ryokai.user.infrastructure.persistence.UserRepository;
import com.example.ryokai.security.jwt.JwtUtil;
import com.example.ryokai.identity.application.RefreshTokenService;
import com.example.ryokai.identity.application.TokenDenylistService;
import com.example.ryokai.integration.email.EmailService;

@Service
public class UserProfileService {

    private static final Logger log = LoggerFactory.getLogger(UserProfileService.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokenService;
    private final RefreshTokenRepository refreshTokenRepository;
    private final EmailService emailService;
    private final JwtUtil jwtUtil;
    private final TokenDenylistService tokenDenylistService;

    public UserProfileService(UserRepository userRepository, PasswordEncoder passwordEncoder,
                              RefreshTokenService refreshTokenService, RefreshTokenRepository refreshTokenRepository,
                              EmailService emailService, JwtUtil jwtUtil,
                              TokenDenylistService tokenDenylistService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.refreshTokenService = refreshTokenService;
        this.refreshTokenRepository = refreshTokenRepository;
        this.emailService = emailService;
        this.jwtUtil = jwtUtil;
        this.tokenDenylistService = tokenDenylistService;
    }

    @Transactional
    public UserResponseDTO updateProfile(User user, UpdateProfileRequestDTO dto) {
        if (dto.email() != null && !dto.email().equals(user.getEmail())) {
            if (userRepository.existsByEmailAndIdNot(dto.email(), user.getId())) {
                throw new IllegalArgumentException("Email is already in use");
            }
            user.setEmail(dto.email());
            user.setEmailVerified(false);
            String token = jwtUtil.generateEmailVerificationToken(user.getEmail(), user.getId());
            // W15-H1: send the verification email only after commit so a rollback
            // cannot leave an email pointing at a change that never persisted.
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    emailService.sendEmailVerification(user.getEmail(), user.getFullName(), token);
                }
            });
        }

        if (dto.fullName() != null) user.setFullName(dto.fullName());
        if (dto.bio() != null) user.setBio(dto.bio());
        if (dto.avatarUrl() != null) user.setAvatarUrl(dto.avatarUrl());
        if (dto.emailNotificationsEnabled() != null) {
            user.setEmailNotificationsEnabled(dto.emailNotificationsEnabled());
        }

        User savedUser = userRepository.save(user);
        return UserResponseDTO.from(savedUser);
    }

    @Transactional
    public void updateAvatarUrl(User user, String avatarUrl) {
        user.setAvatarUrl(avatarUrl);
        userRepository.save(user);
    }

    private static final long MAX_AVATAR_BYTES = 2 * 1024 * 1024; // 2MB before base64 encoding

    @Transactional
    public UserResponseDTO uploadAvatar(User user, org.springframework.web.multipart.MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Avatar file cannot be empty");
        }
        String contentType = file.getContentType();
        if (contentType == null || !contentType.startsWith("image/")) {
            throw new IllegalArgumentException("Avatar must be an image file");
        }
        if (file.getSize() > MAX_AVATAR_BYTES) {
            throw new IllegalArgumentException("Avatar image must be 2MB or smaller");
        }
        try {
            String base64 = java.util.Base64.getEncoder().encodeToString(file.getBytes());
            String dataUrl = "data:" + contentType + ";base64," + base64;

            user.setAvatarUrl(dataUrl);
            User savedUser = userRepository.save(user);
            return UserResponseDTO.from(savedUser);
        } catch (java.io.IOException e) {
            throw new RuntimeException("Failed to read avatar image file", e);
        }
    }

    @Transactional
    public void changePassword(User user, ChangePasswordRequestDTO dto) {
        if (!passwordEncoder.matches(dto.currentPassword(), user.getPassword())) {
            throw new IllegalArgumentException("Current password is incorrect");
        }

        user.setPassword(passwordEncoder.encode(dto.newPassword()));
        user.setTokenVersion(user.getTokenVersion() + 1); // Invalidate active access tokens
        userRepository.save(user);

        // Invalidate ALL refresh tokens  -  force re-login on every device
        refreshTokenService.deleteByUserId(user.getId());

        // W06-C3 fix: also denylist the access token that authenticated THIS request,
        // for parity with logoutAll(). The tokenVersion bump above invalidates all
        // other outstanding access tokens on their next request (the filter re-reads
        // tokenVersion from the DB per request); the denylist additionally kills the
        // current token immediately, including any request already in flight.
        denylistCurrentAccessToken();

        // Send notification email after commit (W15-H1: SMTP failure must not roll back the password change)
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                emailService.sendPasswordChangedNotification(user.getEmail(), user.getUsername(), user.getLastLoginIp());
            }
        });
    }

    /**
     * W06-C3 fix: revoke the access token that authenticated the current request
     * by adding its {@code tokenId} to the in-memory denylist (TTL = remaining
     * access-token lifetime). The token is read from the current request's
     * Authorization header via {@link org.springframework.web.context.request.RequestContextHolder},
     * which Spring MVC populates for every request thread (same pattern as
     * {@code CustomPermissionEvaluator}). Best-effort: if no request/Bearer token
     * is available, the tokenVersion bump remains the safety net.
     */
    private void denylistCurrentAccessToken() {
        try {
            org.springframework.web.context.request.RequestAttributes attrs =
                    org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
            if (attrs instanceof org.springframework.web.context.request.ServletRequestAttributes) {
                String authHeader = ((org.springframework.web.context.request.ServletRequestAttributes) attrs)
                        .getRequest().getHeader("Authorization");
                if (authHeader != null && authHeader.startsWith("Bearer ")) {
                    String tokenId = jwtUtil.extractTokenId(authHeader.substring(7));
                    tokenDenylistService.denyToken(tokenId);
                }
            }
        } catch (Exception e) {
            log.debug("Could not denylist current access token on password change: {}", e.getMessage());
        }
    }

    @Transactional
    public void recordLoginTime(String username, String ip, String userAgent) {
        userRepository.findByUsername(username).ifPresent(user -> {
            user.setLastLoginAt(LocalDateTime.now());
            user.setLastLoginIp(ip);
            user.setLastLoginUserAgent(userAgent);
            userRepository.save(user);
        });
    }

    @Transactional(readOnly = true)
    public List<SessionDTO> getSessions(User user, String currentTokenId) {
        return refreshTokenRepository.findByUser(user).stream()
            .map(token -> new SessionDTO(
                token.getTokenId(), // Assuming the frontend gets the tokenId, or we use DB ID if needed. Let's use tokenId
                token.getDeviceInfo() != null ? token.getDeviceInfo() : "Unknown Device",
                token.getCreatedAt(),
                token.getExpiryDate(),
                token.getTokenId() != null && token.getTokenId().equals(currentTokenId) // check if it's the current one
            ))
            .collect(Collectors.toList());
    }

    @Transactional
    public void revokeSession(User user, String tokenId) {
        refreshTokenRepository.deleteByUserAndTokenId(user, tokenId);
    }

    /**
     * SEC-Min01 fix: logout-all endpoint helper.
     * Spec implies token_version should be incrementable on "logout-all / password change".
     * Previously only changePassword and resetPassword incremented token_version  - 
     * there was no way for a user who suspected compromise to invalidate all other
     * sessions' access tokens without changing their password.
     *
     * This method:
     *   1. Increments user.tokenVersion (invalidates ALL access tokens immediately)
     *   2. Deletes ALL refresh tokens for the user (forces re-login on every device)
     *
     * The caller (AuthController.logoutAll) is responsible for also denylisting
     * the current access token so the caller's own session ends immediately too.
     */
    @Transactional
    public void logoutAll(User user) {
        user.setTokenVersion(user.getTokenVersion() + 1);
        userRepository.save(user);
        refreshTokenService.deleteByUserId(user.getId());
    }
}