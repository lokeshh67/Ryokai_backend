package com.example.taskflow.github.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Links a task to a GitHub pull request. Scalar IDs only - no lazy associations. */
@Entity
@Table(name = "task_pull_links", uniqueConstraints = @UniqueConstraint(
        name = "uk_task_pull_links",
        columnNames = {"taskId", "repoFullName", "prNumber"}))
@Getter
@Setter
@NoArgsConstructor
public class TaskPullLink {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long taskId;

    @Column(nullable = false, length = 255)
    private String repoFullName;

    @Column(nullable = false)
    private Integer prNumber;

    @Column(nullable = false)
    private LocalDateTime linkedAt;

    public TaskPullLink(Long taskId, String repoFullName, Integer prNumber, LocalDateTime linkedAt) {
        this.taskId = taskId;
        this.repoFullName = repoFullName;
        this.prNumber = prNumber;
        this.linkedAt = linkedAt;
    }
}
