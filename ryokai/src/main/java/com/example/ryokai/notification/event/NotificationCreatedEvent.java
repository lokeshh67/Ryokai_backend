package com.example.ryokai.notification.event;

import com.example.ryokai.notification.dto.NotificationDTO;

public record NotificationCreatedEvent(
        NotificationDTO dto,
        String recipientUsername,
        long unreadCount
) {}
