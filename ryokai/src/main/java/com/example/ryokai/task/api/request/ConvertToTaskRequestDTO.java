package com.example.ryokai.task.api.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
public class ConvertToTaskRequestDTO {

    @NotBlank(message = "Task title is required")
    private String title;

    private String description;
    
    private com.example.ryokai.task.domain.model.TaskPriority priority;
    
    private java.time.LocalDate dueDate;
}