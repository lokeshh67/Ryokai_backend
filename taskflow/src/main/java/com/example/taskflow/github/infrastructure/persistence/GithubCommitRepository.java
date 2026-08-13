package com.example.taskflow.github.infrastructure.persistence;

import com.example.taskflow.github.domain.GithubCommit;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GithubCommitRepository extends JpaRepository<GithubCommit, Long> {

    Optional<GithubCommit> findByRepoFullNameAndSha(String repoFullName, String sha);

    List<GithubCommit> findByRepoFullNameOrderByCommittedAtDesc(String repoFullName);

    List<GithubCommit> findByRepoFullNameAndBranchOrderByCommittedAtDesc(String repoFullName, String branch);
}
