package com.example.taskflow.project.infrastructure.persistence;

import com.example.taskflow.project.domain.ProjectRepositoryLink;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProjectRepositoryLinkRepository extends JpaRepository<ProjectRepositoryLink, Long> {

    List<ProjectRepositoryLink> findByProjectIdOrderByLinkedAtAsc(Long projectId);

    Optional<ProjectRepositoryLink> findByProjectIdAndRepoFullName(Long projectId, String repoFullName);

    boolean existsByProjectIdAndRepoFullName(Long projectId, String repoFullName);

    void deleteByProjectIdAndRepoFullName(Long projectId, String repoFullName);
}