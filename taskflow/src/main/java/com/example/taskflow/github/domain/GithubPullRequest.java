package com.example.taskflow.github.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A pull request synced from GitHub (via webhook or live API). */
@Entity
@Table(name = "github_pull_requests")
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode(of = "id")
public class GithubPullRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "repo_full_name", nullable = false, length = 510)
    private String repoFullName;

    @Column(name = "pr_number", nullable = false)
    private Integer prNumber;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String title;

    /** open | closed (merged is derived from mergedAt). */
    @Column(nullable = false, length = 20)
    private String state;

    @Column(name = "author_login", length = 255)
    private String authorLogin;

    @Column(name = "html_url", columnDefinition = "TEXT")
    private String htmlUrl;

    @Column(nullable = false)
    private boolean draft;

    @Column(name = "head_sha", length = 64)
    private String headSha;

    @Column(name = "base_branch", length = 255)
    private String baseBranch;

    @Column
    private Integer additions;

    @Column
    private Integer deletions;

    @Column(name = "changed_files")
    private Integer changedFiles;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "merged_at")
    private LocalDateTime mergedAt;
}
