package com.example.taskflow.github.infrastructure.persistence;

import com.example.taskflow.github.domain.GithubInstallation;
import com.example.taskflow.github.domain.RepositoryConnection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RepositoryConnectionRepository extends JpaRepository<RepositoryConnection, Long> {

    List<RepositoryConnection> findByInstallation(GithubInstallation installation);

    Optional<RepositoryConnection> findByFullName(String fullName);

    /**
     * Scalar fetch of the GITHUB installation id only (the value GitHub's API
     * expects in /app/installations/{id}) - never touch the lazy {@code installation}
     * proxy on a detached entity outside a session (LazyInitializationException).
     * NB: {@code rc.installation.id} is the LOCAL row id, not the GitHub id.
     */
    @Query("select rc.installation.installationId from RepositoryConnection rc where rc.fullName = :fullName")
    Optional<Long> findInstallationIdByFullName(@Param("fullName") String fullName);

    List<RepositoryConnection> findAllByOrderByFullNameAsc();
}
