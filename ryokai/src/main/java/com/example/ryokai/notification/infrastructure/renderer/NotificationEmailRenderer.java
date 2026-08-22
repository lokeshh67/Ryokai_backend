package com.example.ryokai.notification.infrastructure.renderer;

import com.example.ryokai.task.domain.model.Task;
import com.example.ryokai.user.domain.User;
import com.example.ryokai.notification.event.NotificationEvent;

public interface NotificationEmailRenderer {
    boolean supports(NotificationEvent event);
    void renderAndSend(User recipient, User actor, Task task, String dedupKey);
}