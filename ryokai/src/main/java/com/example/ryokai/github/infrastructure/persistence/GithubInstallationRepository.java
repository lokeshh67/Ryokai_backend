package com.example.ryokai.github.infrastructure.persistence;

import com.example.ryokai.github.domain.GithubInstallation;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GithubInstallationRepository extends JpaRepository<GithubInstallation, Long> {

    Optional<GithubInstallation> findByInstallationId(Long installationId);

    Optional<GithubInstallation> findByAccountLogin(String accountLogin);
}
