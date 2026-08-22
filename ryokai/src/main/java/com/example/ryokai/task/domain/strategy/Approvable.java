package com.example.ryokai.task.domain.strategy;

import com.example.ryokai.task.domain.model.Task;
import com.example.ryokai.user.domain.User;

public interface Approvable {
    boolean canSubmit(User u, Task t);
    boolean canApprove(User u, Task t);
    boolean canReject(User u, Task t);
}
