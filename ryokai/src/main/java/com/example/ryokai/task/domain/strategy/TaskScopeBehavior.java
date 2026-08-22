package com.example.ryokai.task.domain.strategy;

import com.example.ryokai.task.domain.model.Task;
import com.example.ryokai.task.domain.model.TaskStatus;
import com.example.ryokai.user.domain.User;

public interface TaskScopeBehavior {
    TaskStatus initialStatus();
    boolean canBeReviewed();
    boolean canBeSubmitted();
    void onComplete(Task t, User u);
}
