package com.example.taskflow.github.infrastructure.persistence;

import com.example.taskflow.github.domain.GithubPullRequest;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GithubPullRequestRepository extends JpaRepository<GithubPullRequest, Long> {

    Optional<GithubPullRequest> findByRepoFullNameAndPrNumber(String repoFullName, Integer prNumber);

    List<GithubPullRequest> findByRepoFullNameOrderByUpdatedAtDesc(String repoFullName);

    List<GithubPullRequest> findByRepoFullNameAndStateOrderByUpdatedAtDesc(String repoFullName, String state);

    long countByRepoFullNameAndState(String repoFullName, String state);

    long countByRepoFullNameAndMergedAtIsNotNull(String repoFullName);
}
