package com.example.ryokai.github.infrastructure.persistence;

import com.example.ryokai.github.domain.GithubCommit;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GithubCommitRepository extends JpaRepository<GithubCommit, Long> {

    Optional<GithubCommit> findFirstByRepoFullNameAndShaOrderByCommittedAtDescIdDesc(String repoFullName, String sha);

    List<GithubCommit> findByRepoFullNameOrderByCommittedAtDesc(String repoFullName);

    List<GithubCommit> findByRepoFullNameAndBranchOrderByCommittedAtDesc(String repoFullName, String branch);
}
