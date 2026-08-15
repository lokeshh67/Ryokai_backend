package com.example.taskflow.github.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
 * Tracks a GitHub collaborator invite issued on behalf of a repo owner to a
 * project collaborator. GitHub itself emails the invitation to the invitee's
 * GitHub address; this row tracks the outcome for the UI (pending / accepted /
 * failed). Invites are issued under the repo owner's grant, via the app's
 * installation token (Administration: write).
 */
@Entity
@Table(
        name = "repo_invitations",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_repo_invite",
                columnNames = {"project_id", "repo_full_name", "invitee_user_id"})
)
@Getter
@Setter
@NoArgsConstructor
public class RepoInvitation {

    public enum Status {
        PENDING,
        ACCEPTED,
        FAILED,
        REMOVED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(name = "repo_full_name", nullable = false, length = 510)
    private String repoFullName;

    @Column(name = "invitee_user_id", nullable = false)
    private Long inviteeUserId;

    @Column(name = "github_invitation_id", length = 64)
    private String githubInvitationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private Status status = Status.PENDING;

    @CreationTimestamp
    @Column(name = "invited_at", nullable = false, updatable = false)
    private LocalDateTime invitedAt;
}
