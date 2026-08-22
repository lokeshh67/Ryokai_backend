package com.example.ryokai.crew.infrastructure.persistence;

import com.example.ryokai.crew.domain.CrewRepoShare;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CrewRepoShareRepository extends JpaRepository<CrewRepoShare, Long> {

    List<CrewRepoShare> findByProjectIdOrderBySharedAtAsc(Long projectId);

    List<CrewRepoShare> findByRepoFullName(String repoFullName);

    Optional<CrewRepoShare> findByProjectIdAndRepoFullName(Long projectId, String repoFullName);

    boolean existsByProjectIdAndRepoFullName(Long projectId, String repoFullName);

    void deleteByProjectIdAndRepoFullName(Long projectId, String repoFullName);
}
