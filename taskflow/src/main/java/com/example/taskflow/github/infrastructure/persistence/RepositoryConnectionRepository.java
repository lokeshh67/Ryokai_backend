package com.example.taskflow.github.infrastructure.persistence;

import com.example.taskflow.github.domain.GithubInstallation;
import com.example.taskflow.github.domain.RepositoryConnection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RepositoryConnectionRepository extends JpaRepository<RepositoryConnection, Long> {

    List<RepositoryConnection> findByInstallation(GithubInstallation installation);

    Optional<RepositoryConnection> findByFullName(String fullName);

    List<RepositoryConnection> findAllByOrderByFullNameAsc();
}
