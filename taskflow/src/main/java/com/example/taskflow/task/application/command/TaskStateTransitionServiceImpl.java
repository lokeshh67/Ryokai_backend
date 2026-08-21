package com.example.taskflow.task.application.command;

import com.example.taskflow.crew.domain.CrewMember;
import com.example.taskflow.task.domain.model.Task;
import com.example.taskflow.task.domain.model.TaskDependency;
import com.example.taskflow.task.domain.model.TaskMode;
import com.example.taskflow.task.domain.model.TaskStatus;
import com.example.taskflow.user.domain.User;
import com.example.taskflow.task.api.response.TaskResponseDTO;
import com.example.taskflow.shared.exception.UnauthorizedActionException;
import com.example.taskflow.shared.events.DomainEventPublisher;
import com.example.taskflow.task.mapper.TaskResponseMapper;
import com.example.taskflow.notification.event.NotificationEvent;
import com.example.taskflow.task.infrastructure.persistence.TaskDependencyRepository;
import com.example.taskflow.task.infrastructure.persistence.TaskEvidenceRepository;
import com.example.taskflow.task.infrastructure.persistence.TaskRepository;
import com.example.taskflow.task.event.TaskStatusChangedEvent;
import com.example.taskflow.task.domain.strategy.Approvable;
import com.example.taskflow.task.domain.strategy.TaskLifecycleStrategy;
import com.example.taskflow.task.application.strategy.TaskStrategyFactory;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Map;
import com.example.taskflow.integration.websocket.RealtimeBroadcaster;
import com.example.taskflow.notification.application.NotificationService;
import com.example.taskflow.task.application.orchestration.TaskAuditService;

@Service
@RequiredArgsConstructor
public class TaskStateTransitionServiceImpl implements TaskStateTransitionService {

    private final TaskRepository taskRepository;
    private final TaskDependencyRepository taskDependencyRepository;
    private final TaskEvidenceRepository taskEvidenceRepository;
    private final TaskAuditService taskAuditService;
    private final NotificationService notificationService;
    private final RealtimeBroadcaster realtimeBroadcaster;
    private final TaskStrategyFactory taskStrategyFactory;
    private final DomainEventPublisher domainEventPublisher;
    private final TaskResponseMapper taskResponseMapper;

    @Override
    @Transactional
    public TaskResponseDTO completePersonalTask(Long taskId, User user) {
        Task task = getTask(taskId);
        validateNotTerminal(task);
        if (!task.isPersonal()) {
            throw new UnauthorizedActionException("You can only complete your own personal tasks.");
        }
        if (!taskStrategyFactory.get(task).canComplete(user, task)) {
            throw new UnauthorizedActionException("You can only complete your own personal tasks.");
        }

        validateDependenciesResolved(taskId);

        TaskStatus fromStatus = task.getCurrentStatus();
        task.setCurrentStatus(TaskStatus.COMPLETED);
        Task updated = taskRepository.save(task);

        taskAuditService.recordStatus(updated, fromStatus.name(), "COMPLETED", "COMPLETED", user, "Personal task completed");
        domainEventPublisher.publish(new TaskStatusChangedEvent(updated.getId(), user.getId(), fromStatus, TaskStatus.COMPLETED, "Personal task completed"));
        
        TaskResponseDTO dto = taskResponseMapper.mapToTaskResponseDTO(updated);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                realtimeBroadcaster.broadcastTaskUpdate(dto, updated.getId());
            }
        });
        return dto;
    }

    @Override
    @Transactional
    public TaskResponseDTO submitTask(Long taskId, User user) {
        Task task = getTask(taskId);
        validateNotTerminal(task);
        Approvable approvable = requireApprovable(task);

        if (!approvable.canSubmit(user, task)) {
            throw new UnauthorizedActionException("You are not authorized to submit this task.");
        }
        if (task.getCurrentStatus() != TaskStatus.IN_PROGRESS && task.getCurrentStatus() != TaskStatus.TODO) {
            throw new IllegalStateException("Only TODO, IN_PROGRESS or ASSIGNED tasks can be submitted.");
        }

        // Org tasks must carry at least one non-deleted evidence item before they can be submitted for review.
        if (task.getMode() == TaskMode.ORG) {
            long evidenceCount = taskEvidenceRepository.findByTask_Id(taskId).stream()
                    .filter(evidence -> !evidence.isDeleted())
                    .count();
            if (evidenceCount == 0) {
                throw new IllegalStateException("Org tasks must have at least one evidence item before submission.");
            }
        }

        validateDependenciesResolved(taskId);

        TaskStatus fromStatus = task.getCurrentStatus();
        task.setCurrentStatus(TaskStatus.SUBMITTED);
        task.setRejectionReason(null);
        Task updated = taskRepository.save(task);
        taskAuditService.recordStatus(updated, fromStatus.name(), "SUBMITTED", "SUBMITTED", user, null);
        domainEventPublisher.publish(new TaskStatusChangedEvent(updated.getId(), user.getId(), fromStatus, TaskStatus.SUBMITTED, null));
        
        notificationService.createAndSend(task.getCreator(), user, NotificationEvent.TASK_SUBMITTED,
            "Task Submitted", "Task " + task.getTitle() + " has been submitted for review.", updated, "task-submitted:" + task.getId(), user);
            
        TaskResponseDTO dto = taskResponseMapper.mapToTaskResponseDTO(updated);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                realtimeBroadcaster.broadcastTaskUpdate(dto, updated.getId());
            }
        });
        return dto;
    }

    @Override
    @Transactional
    public TaskResponseDTO approveTask(Long taskId, User reviewer) {
        Task task = getTask(taskId);
        validateNotTerminal(task);
        Approvable approvable = requireApprovable(task);
        
        if (!approvable.canApprove(reviewer, task)) {
            throw new UnauthorizedActionException("You are not authorized to approve this task.");
        }
        if (task.getCurrentStatus() != TaskStatus.SUBMITTED) {
            throw new IllegalStateException("Only SUBMITTED tasks can be approved");
        }

        TaskStatus fromStatus = task.getCurrentStatus();
        task.setCurrentStatus(TaskStatus.APPROVED);
        task.setReviewer(reviewer);
        task.setRejectionReason(null);
        Task updated = taskRepository.save(task);
        
        taskAuditService.recordStatus(updated, fromStatus.name(), "APPROVED", "APPROVED", reviewer, null);
        domainEventPublisher.publish(new TaskStatusChangedEvent(updated.getId(), reviewer.getId(), fromStatus, TaskStatus.APPROVED, null));
        notificationService.createAndSend(task.getAssignee(), reviewer, NotificationEvent.TASK_APPROVED,
            "Task Approved", "Your task " + task.getTitle() + " was approved.", updated, "task-approved:" + task.getId(), reviewer);
            
        List<TaskDependency> dependents = taskDependencyRepository.findByDependsOn_Id(taskId);
        for (TaskDependency dep : dependents) {
            Task blockedTask = dep.getTask();
            if (blockedTask.getAssignee() != null && !blockedTask.getAssignee().getId().equals(reviewer.getId())) {
                notificationService.createAndSend(blockedTask.getAssignee(), reviewer, NotificationEvent.DEPENDENCY_RESOLVED,
                    "Dependency resolved: " + task.getTitle(), "A blocking task has been approved.", blockedTask, "dep-resolved:" + taskId + ":" + blockedTask.getId(), reviewer);
            }
        }

        TaskResponseDTO dto = taskResponseMapper.mapToTaskResponseDTO(updated);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                realtimeBroadcaster.broadcastTaskUpdate(dto, updated.getId());
            }
        });
        return dto;
    }

    @Override
    @Transactional
    public TaskResponseDTO rejectTask(Long taskId, User reviewer, String reason) {
        Task task = getTask(taskId);
        validateNotTerminal(task);
        Approvable approvable = requireApprovable(task);
        
        if (!approvable.canReject(reviewer, task)) {
            throw new UnauthorizedActionException("You are not authorized to reject this task.");
        }
        if (task.getCurrentStatus() != TaskStatus.SUBMITTED) {
            throw new IllegalStateException("Only SUBMITTED tasks can be rejected");
        }

        TaskStatus fromStatus = task.getCurrentStatus();
        task.setCurrentStatus(TaskStatus.REJECTED);
        task.setReviewer(reviewer);
        task.setRejectionReason(reason);
        User assignee = task.getAssignee();
        
        Task updated = taskRepository.save(task);
        taskAuditService.recordStatus(updated, fromStatus.name(), "REJECTED", "REJECTED", reviewer, reason);
        domainEventPublisher.publish(new TaskStatusChangedEvent(updated.getId(), reviewer.getId(), fromStatus, TaskStatus.REJECTED, reason));
        
        if (assignee != null) {
            notificationService.createAndSend(assignee, reviewer, NotificationEvent.TASK_REJECTED,
                "Task Rejected", "Your task " + task.getTitle() + " was rejected. Reason: " + reason, updated, "task-rejected:" + task.getId(), reviewer);
        }
            
        TaskResponseDTO dto = taskResponseMapper.mapToTaskResponseDTO(updated);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                realtimeBroadcaster.broadcastTaskUpdate(dto, updated.getId());
            }
        });
        return dto;
    }

    @Override
    @Transactional
    public TaskResponseDTO recallTask(Long taskId, User user) {
        Task task = getTask(taskId);
        if (!taskStrategyFactory.get(task).canRecall(user, task)) {
            throw new UnauthorizedActionException("Only the assignee can recall a submitted task.");
        }
        if (task.getCurrentStatus() != TaskStatus.SUBMITTED) {
            throw new IllegalStateException("Only SUBMITTED tasks can be recalled.");
        }

        TaskStatus fromStatus = task.getCurrentStatus();
        task.setCurrentStatus(TaskStatus.IN_PROGRESS);
        Task updated = taskRepository.save(task);
        
        taskAuditService.recordStatus(updated, fromStatus.name(), "IN_PROGRESS", "RECALLED", user,
                "Assignee recalled submission", Map.of("recalledBy", user.getUsername()));
        domainEventPublisher.publish(new TaskStatusChangedEvent(updated.getId(), user.getId(), fromStatus, TaskStatus.IN_PROGRESS, "Assignee recalled submission"));

        if (task.getCreator() != null && !task.getCreator().getId().equals(user.getId())) {
            notificationService.createAndSend(task.getCreator(), user, NotificationEvent.TASK_SUBMITTED,
                "Task Recalled", "Task " + task.getTitle() + " was recalled.", updated, "task-recalled:" + task.getId(), user);
        }

        TaskResponseDTO dto = taskResponseMapper.mapToTaskResponseDTO(updated);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                realtimeBroadcaster.broadcastTaskUpdate(dto, updated.getId());
            }
        });
        return dto;
    }


    @Override
    @Transactional
    public TaskResponseDTO completeCrewTask(Long taskId, User user) {
        Task task = getTask(taskId);
        validateNotTerminal(task);
        if (task.getCrew() == null) {
            throw new IllegalArgumentException("This endpoint is only for crew tasks.");
        }
        if (!taskStrategyFactory.get(task).canComplete(user, task)) {
            throw new UnauthorizedActionException("Only crew members can complete crew tasks.");
        }
        if (task.getCurrentStatus() != TaskStatus.IN_PROGRESS && task.getCurrentStatus() != TaskStatus.TODO) {
            throw new IllegalStateException("Only TODO or ASSIGNED crew tasks can be completed.");
        }

        validateDependenciesResolved(taskId);

        TaskStatus fromStatus = task.getCurrentStatus();
        if (fromStatus == TaskStatus.TODO && task.getAssignee() == null) {
            task.setAssignee(user);
        }

        task.setCurrentStatus(TaskStatus.COMPLETED);
        Task updated = taskRepository.save(task);
        taskAuditService.recordStatus(updated, fromStatus.name(), "COMPLETED", "COMPLETED", user, "Crew task marked complete");
        domainEventPublisher.publish(new TaskStatusChangedEvent(updated.getId(), user.getId(), fromStatus, TaskStatus.COMPLETED, "Crew task marked complete"));

        if (task.getCrew().getMembers() != null) {
            for (CrewMember cm : task.getCrew().getMembers()) {
                if (cm.getUser() != null && !cm.getUser().getId().equals(user.getId())) {
                    notificationService.createAndSend(cm.getUser(), user, NotificationEvent.TASK_APPROVED,
                        "Crew Task Completed", "Crew task " + task.getTitle() + " completed.", updated, "crew-task-completed:" + task.getId() + ":" + cm.getUser().getId(), user);
                }
            }
        }

        TaskResponseDTO dto = taskResponseMapper.mapToTaskResponseDTO(updated);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                realtimeBroadcaster.broadcastTaskUpdate(dto, updated.getId());
            }
        });
        return dto;
    }

    @Override
    @Transactional
    public TaskResponseDTO claimTask(Long taskId, User user) {
        Task task = getTask(taskId);
        validateNotTerminal(task);
        if (task.getCrew() == null) {
            throw new IllegalArgumentException("Only crew tasks can be claimed.");
        }
        if (task.getCurrentStatus() != TaskStatus.TODO) {
            throw new IllegalStateException("Only unclaimed crew tasks can be claimed.");
        }
        if (task.getAssignee() != null) {
            throw new IllegalStateException("This task is already claimed");
        }
        // Null-safe member check (F-015): crews with an uninitialized member
        // collection must not NPE here — they simply have no members to match.
        boolean isCrewMember = task.getCrew().getMembers() != null && task.getCrew().getMembers().stream()
                .anyMatch(cm -> cm.getUser() != null && cm.getUser().getId().equals(user.getId()));
        if (!isCrewMember && !user.isSuperAdmin()) {
            throw new UnauthorizedActionException("You must be a member of this crew to claim a task.");
        }
        // Crew project tasks: only the project creator / explicit collaborators
        // can claim (act). Other crew members are view-only on the project.
        if (task.getProject() != null && !user.isSuperAdmin()) {
            com.example.taskflow.project.domain.Project p = task.getProject();
            boolean isProjectCreator = p.getCreatedBy() != null && p.getCreatedBy().getId().equals(user.getId());
            boolean isCollaborator = p.getCollaborators() != null && p.getCollaborators().stream()
                    .anyMatch(c -> c.getId().equals(user.getId()));
            if (!isProjectCreator && !isCollaborator) {
                throw new UnauthorizedActionException("Only project collaborators can claim tasks in this project.");
            }
        }

        TaskStatus fromStatus = task.getCurrentStatus();
        task.setAssignee(user);
        task.setCurrentStatus(TaskStatus.IN_PROGRESS);
        
        Task updated;
        try {
            updated = taskRepository.save(task);
        } catch (org.springframework.dao.OptimisticLockingFailureException e) {
            throw new IllegalStateException("Task already claimed");
        }

        taskAuditService.recordStatus(updated, fromStatus.name(), "IN_PROGRESS", "CLAIMED", user, "Task claimed", Map.of("claimedBy", user.getUsername()));
        domainEventPublisher.publish(new TaskStatusChangedEvent(updated.getId(), user.getId(), fromStatus, TaskStatus.IN_PROGRESS, "Task claimed"));

        if (task.getCreator() != null && !task.getCreator().getId().equals(user.getId())) {
            notificationService.createAndSend(task.getCreator(), user, NotificationEvent.TASK_ASSIGNED,
                "Task Claimed", "Crew task " + task.getTitle() + " was claimed.", updated, "crew-task-claimed:" + task.getId(), user);
        }

        TaskResponseDTO dto = taskResponseMapper.mapToTaskResponseDTO(updated);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                realtimeBroadcaster.broadcastTaskUpdate(dto, updated.getId());
            }
        });
        return dto;
    }

    private Task getTask(Long taskId) {
        return taskRepository.findById(taskId)
                .orElseThrow(() -> new IllegalArgumentException("Task not found with ID: " + taskId));
    }

    private Approvable requireApprovable(Task task) {
        TaskLifecycleStrategy s = taskStrategyFactory.get(task);
        if (!(s instanceof Approvable)) {
            throw new UnauthorizedActionException("Task mode " + s.getSupportedMode() + " does not support approvals");
        }
        return (Approvable) s;
    }

    private void validateNotTerminal(Task task) {
        if (task.getCurrentStatus() != null && task.getCurrentStatus().isTerminal()) {
            throw new IllegalStateException("Task is already in terminal state " + task.getCurrentStatus() + " and cannot be modified.");
        }
    }

    private void validateDependenciesResolved(Long taskId) {
        List<TaskDependency> dependencies = taskDependencyRepository.findByTask_Id(taskId);
        for (TaskDependency dep : dependencies) {
            TaskStatus status = dep.getDependsOn().getCurrentStatus();
            if (status != TaskStatus.COMPLETED && status != TaskStatus.APPROVED) {
                throw new IllegalStateException("Cannot submit or complete task: Blocked by unresolved task '" + dep.getDependsOn().getTitle() + "'");
            }
        }
    }
}