package com.example.ryokai.task.application.command;
import com.example.ryokai.task.api.request.TaskAssignmentCommand;
import com.example.ryokai.task.api.response.TaskResponseDTO;

public interface TaskAssignmentService {
    TaskResponseDTO assignTask(TaskAssignmentCommand cmd);
}
