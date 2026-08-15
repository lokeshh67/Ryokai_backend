package com.example.taskflow.github.infrastructure.persistence;

import com.example.taskflow.github.domain.TaskPullLink;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TaskPullLinkRepository extends JpaRepository<TaskPullLink, Long> {

    List<TaskPullLink> findByTaskIdOrderByLinkedAtDesc(Long taskId);

    boolean existsByTaskIdAndRepoFullNameAndPrNumber(Long taskId, String repoFullName, Integer prNumber);

    void deleteByTaskIdAndRepoFullNameAndPrNumber(Long taskId, String repoFullName, Integer prNumber);
}
