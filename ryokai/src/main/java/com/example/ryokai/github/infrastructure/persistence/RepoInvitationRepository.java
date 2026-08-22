package com.example.ryokai.github.infrastructure.persistence;

import com.example.ryokai.github.domain.RepoInvitation;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RepoInvitationRepository extends JpaRepository<RepoInvitation, Long> {

    List<RepoInvitation> findByProjectIdOrderByInvitedAtAsc(Long projectId);

    Optional<RepoInvitation> findByProjectIdAndRepoFullNameAndInviteeUserId(
            Long projectId, String repoFullName, Long inviteeUserId);

    boolean existsByProjectIdAndRepoFullNameAndInviteeUserId(
            Long projectId, String repoFullName, Long inviteeUserId);

    void deleteByProjectIdAndRepoFullName(Long projectId, String repoFullName);
}
