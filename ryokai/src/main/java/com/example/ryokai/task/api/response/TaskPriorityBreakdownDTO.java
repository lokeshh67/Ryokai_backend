package com.example.ryokai.task.api.response;

import com.example.ryokai.task.domain.model.TaskPriority;

public record TaskPriorityBreakdownDTO(TaskPriority priority, long count, String color) {}
