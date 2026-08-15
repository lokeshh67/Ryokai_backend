package com.example.taskflow.github.application;

import com.example.taskflow.github.domain.GithubPullRequest;
import com.example.taskflow.github.domain.RepositoryConnection;
import com.example.taskflow.github.domain.TaskPullLink;
import com.example.taskflow.github.dto.TaskPullLinkDTO;
import com.example.taskflow.github.infrastructure.persistence.GithubPullRequestRepository;
import com.example.taskflow.github.infrastructure.persistence.RepositoryConnectionRepository;
import com.example.taskflow.github.infrastructure.persistence.TaskPullLinkRepository;
import com.example.taskflow.task.infrastructure.persistence.TaskRepository;
import com.example.taskflow.user.domain.User;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Task &lt;-&gt; pull request links. Linking is idempotent and requires the caller to
 * (a) have a GitHub connection, (b) be able to see the repo, and (c) reference a PR
 * the workspace mirror already knows (sync the repository first). Task-level
 * authorization (TASK_VIEW / TASK_UPDATE) is enforced by the controller.
 */
@Service
public class TaskPullLinkService {

    private final TaskRepository taskRepository;
    private final TaskPullLinkRepository linkRepository;
    private final GithubPullRequestRepository pullRequestRepository;
    private final RepositoryConnectionRepository repositoryRepository;
    private final GithubUserAccessService accessService;

    public TaskPullLinkService(
            TaskRepository taskRepository,
            TaskPullLinkRepository linkRepository,
            GithubPullRequestRepository pullRequestRepository,
            RepositoryConnectionRepository repositoryRepository,
            GithubUserAccessService accessService) {
        this.taskRepository = taskRepository;
        this.linkRepository = linkRepository;
        this.pullRequestRepository = pullRequestRepository;
        this.repositoryRepository = repositoryRepository;
        this.accessService = accessService;
    }

    private void requireRepoAccess(User user, String fullName) {
        if (accessService.connectionFor(user).isEmpty()) {
            throw new GithubException("Connect your GitHub account to link pull requests");
        }
        if (repositoryRepository.findByFullName(fullName).isEmpty()) {
            throw new GithubException("Repository not connected: " + fullName);
        }
        if (!accessService.canAccess(user, fullName)) {
            throw new GithubException("You don't have access to this repository: " + fullName);
        }
    }

    @Transactional
    public TaskPullLinkDTO link(Long taskId, String repoFullName, Integer prNumber, User currentUser) {
        if (!taskRepository.existsById(taskId)) {
            throw new IllegalArgumentException("Task not found: " + taskId);
        }
        String fullName = repoFullName.trim();
        requireRepoAccess(currentUser, fullName);
        // The PR must exist in the workspace mirror so we can show real metadata.
        GithubPullRequest pr = pullRequestRepository.findByRepoFullNameAndPrNumber(fullName, prNumber)
                .orElseThrow(() -> new GithubException(
                        "Pull request #" + prNumber + " not found in " + fullName
                                + " - sync the repository first"));

        if (!linkRepository.existsByTaskIdAndRepoFullNameAndPrNumber(taskId, fullName, prNumber)) {
            linkRepository.save(new TaskPullLink(taskId, fullName, prNumber, LocalDateTime.now()));
        }
        return toDto(new TaskPullLink(taskId, fullName, prNumber, LocalDateTime.now()), pr);
    }

    @Transactional
    public void unlink(Long taskId, String repoFullName, Integer prNumber) {
        linkRepository.deleteByTaskIdAndRepoFullNameAndPrNumber(taskId, repoFullName.trim(), prNumber);
    }

    @Transactional(readOnly = true)
    public List<TaskPullLinkDTO> listForTask(Long taskId) {
        return linkRepository.findByTaskIdOrderByLinkedAtDesc(taskId).stream()
                .map(link -> {
                    GithubPullRequest pr = pullRequestRepository
                            .findByRepoFullNameAndPrNumber(link.getRepoFullName(), link.getPrNumber())
                            .orElse(null);
                    return toDto(link, pr);
                })
                .toList();
    }

    private TaskPullLinkDTO toDto(TaskPullLink link, GithubPullRequest pr) {
        return new TaskPullLinkDTO(
                link.getRepoFullName(),
                link.getPrNumber(),
                pr != null ? pr.getTitle() : null,
                pr != null ? pr.getState() : null,
                pr != null ? pr.getHtmlUrl() : null,
                pr != null ? pr.getAuthorLogin() : null,
                pr != null ? pr.getAdditions() : null,
                pr != null ? pr.getDeletions() : null,
                link.getLinkedAt());
    }
}
