package com.example.ryokai.task.domain.strategy;

import com.example.ryokai.task.domain.model.Task;
import com.example.ryokai.user.domain.User;

public interface Claimable {
    boolean canClaim(User u, Task t);
}
