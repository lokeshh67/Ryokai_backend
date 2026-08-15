package com.example.taskflow.crew.domain;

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
import org.hibernate.annotations.CreationTimestamp;

/**
 * Federated crew repo share: a crew member brings THEIR OWN connected GitHub
 * repository into a crew project. There is no single account and no global hub -
 * every share has exactly one owner (the member who owns the repo), and access
 * flows through that ownership.
 */
@Entity
@Table(
        name = "crew_repo_shares",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_crew_share_project_repo",
                columnNames = {"project_id", "repo_full_name"})
)
@Getter
@Setter
@NoArgsConstructor
public class CrewRepoShare {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "crew_id", nullable = false)
    private Long crewId;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(name = "repo_full_name", nullable = false, length = 510)
    private String repoFullName;

    @Column(name = "owner_user_id", nullable = false)
    private Long ownerUserId;

    @CreationTimestamp
    @Column(name = "shared_at", nullable = false, updatable = false)
    private LocalDateTime sharedAt;
}
