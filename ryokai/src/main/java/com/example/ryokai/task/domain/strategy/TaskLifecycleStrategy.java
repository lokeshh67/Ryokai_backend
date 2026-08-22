package com.example.ryokai.task.domain.strategy;

import com.example.ryokai.task.domain.model.Task;
import com.example.ryokai.task.domain.model.TaskMode;
import com.example.ryokai.task.domain.model.TaskStatus;
import com.example.ryokai.user.domain.User;
import java.util.Set;

public interface TaskLifecycleStrategy {
    TaskMode getSupportedMode();

    boolean canCreate(User u, com.example.ryokai.task.api.request.TaskRequestDTO request);
    boolean canView(User u, Task t);
    boolean canEdit(User u, Task t);
    boolean canDelete(User u, Task t);
    boolean canReassign(User u, Task t);
    boolean canArchive(User u, Task t);
    boolean canEditDependency(User u, Task t);
    boolean canComplete(User u, Task t);
    boolean canRecall(User u, Task t);
    boolean validateDependencyLink(Task source, Task target);
    Set<TaskStatus> allowedTransitions(Task t);
}
