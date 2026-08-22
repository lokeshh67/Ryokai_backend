package com.example.ryokai.notification.infrastructure.renderer;

import org.springframework.stereotype.Component;

import com.example.ryokai.integration.email.EmailService;
import com.example.ryokai.notification.event.NotificationEvent;
import com.example.ryokai.task.domain.model.Task;
import com.example.ryokai.user.domain.User;

@Component
public class TaskApprovedEmailRenderer implements NotificationEmailRenderer {

    private final EmailService emailService;

    public TaskApprovedEmailRenderer(EmailService emailService) {
        this.emailService = emailService;
    }

    @Override
    public boolean supports(NotificationEvent event) {
        return event == NotificationEvent.TASK_APPROVED;
    }

    @Override
    public void renderAndSend(User recipient, User actor, Task task, String dedupKey) {
        if (task != null) {
            emailService.sendTaskReviewNotification(
                    recipient.getEmail(), 
                    recipient.getUsername(), 
                    task.getTitle(), 
                    task.getId(), 
                    "APPROVED", 
                    actor != null ? actor.getUsername() : "Reviewer", 
                    null
            );
        }
    }
}
