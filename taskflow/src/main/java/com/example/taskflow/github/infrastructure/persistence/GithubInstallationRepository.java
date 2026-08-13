package com.example.taskflow.github.infrastructure.persistence;

import com.example.taskflow.github.domain.GithubInstallation;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GithubInstallationRepository extends JpaRepository<GithubInstallation, Long> {

    Optional<GithubInstallation> findByInstallationId(Long installationId);

    Optional<GithubInstallation> findByAccountLogin(String accountLogin);
}
