package com.example.ryokai.github.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A commit synced from GitHub (push webhook or live API). */
@Entity
@Table(name = "github_commits", uniqueConstraints = @UniqueConstraint(name = "uq_github_commit", columnNames = {"repo_full_name", "sha"}))
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode(of = "id")
public class GithubCommit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "repo_full_name", nullable = false, length = 510)
    private String repoFullName;

    @Column(nullable = false, length = 64)
    private String sha;

    @Column(columnDefinition = "TEXT")
    private String message;

    @Column(name = "author_name", length = 255)
    private String authorName;

    @Column(name = "author_email", length = 255)
    private String authorEmail;

    @Column(name = "author_login", length = 255)
    private String authorLogin;

    @Column(name = "avatar_url", columnDefinition = "TEXT")
    private String avatarUrl;

    @Column(name = "html_url", columnDefinition = "TEXT")
    private String htmlUrl;

    /** Branch this commit was pushed to (populated by push webhooks). */
    @Column(length = 255)
    private String branch;

    @Column(name = "committed_at")
    private LocalDateTime committedAt;
}
