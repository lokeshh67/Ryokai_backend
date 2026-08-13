package com.example.taskflow.github.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A repository the GitHub App has been installed on. */
@Entity
@Table(name = "repository_connections")
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode(of = "id")
public class RepositoryConnection {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "installation_id", nullable = false)
    private GithubInstallation installation;

    @Column(nullable = false, length = 255)
    private String owner;

    @Column(nullable = false, length = 255)
    private String name;

    @Column(name = "full_name", nullable = false, unique = true, length = 510)
    private String fullName;

    @Column(name = "is_private", nullable = false)
    private boolean privateRepo;

    @Column(name = "default_branch", length = 255)
    private String defaultBranch;

    /** Snapshot of the fine-grained permissions granted to the app (JSON). */
    @Column(name = "permissions_json", columnDefinition = "TEXT")
    private String permissionsJson;

    @Column(name = "synced_at")
    private LocalDateTime syncedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    void onCreate() {
        createdAt = LocalDateTime.now();
    }
}
