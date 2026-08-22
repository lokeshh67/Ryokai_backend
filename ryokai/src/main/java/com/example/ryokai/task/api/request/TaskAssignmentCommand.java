package com.example.ryokai.task.api.request;

import com.example.ryokai.task.domain.model.TaskScope;
import com.example.ryokai.user.domain.User;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class TaskAssignmentCommand {
    private final TaskRequestDTO request;
    private final User assignor;
    private final User assignee;
    private final TaskScope scope;
}