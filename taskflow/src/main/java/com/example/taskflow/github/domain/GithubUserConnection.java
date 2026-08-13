package com.example.taskflow.github.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * A Ryokai user's personal GitHub account authorization (the per-user gate of the
 * GitHub integration, mirroring Linear's "Connect your GitHub account" flow).
 *
 * <p>The workspace-level GitHub App installation stays global; this row binds the
 * user's GitHub identity so every GitHub surface can be scoped to what THIS user
 * may see. The OAuth access token is stored server-side and never returned to the
 * frontend.
 */
@Entity
@Table(name = "github_user_connections")
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode(of = "id")
public class GithubUserConnection {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "github_user_id", nullable = false)
    private Long githubUserId;

    @Column(name = "github_login", nullable = false, length = 255)
    private String githubLogin;

    @Column(name = "access_token", nullable = false, columnDefinition = "TEXT")
    private String accessToken;

    @Column(name = "token_scope", length = 255)
    private String tokenScope;

    @Column(name = "connected_at", nullable = false, updatable = false)
    private LocalDateTime connectedAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    void onCreate() {
        connectedAt = LocalDateTime.now();
        updatedAt = connectedAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
