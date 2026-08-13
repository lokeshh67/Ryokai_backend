package com.example.taskflow.github.infrastructure.persistence;

import com.example.taskflow.github.domain.GithubUserConnection;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GithubUserConnectionRepository extends JpaRepository<GithubUserConnection, Long> {

    Optional<GithubUserConnection> findByUserId(Long userId);

    Optional<GithubUserConnection> findByGithubUserId(Long githubUserId);

    void deleteByUserId(Long userId);
}
