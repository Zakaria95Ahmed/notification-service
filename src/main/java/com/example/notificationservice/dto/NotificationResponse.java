package com.example.notificationservice.dto;

import com.example.notificationservice.entity.Notification;
import com.example.notificationservice.enums.NotificationType;

import java.time.Instant;

/** Public view of a notification. The stored message body (full email HTML) is intentionally not exposed. */
public record NotificationResponse(
        Long id,
        NotificationType type,
        String subject,
        String transactionReference,
        boolean read,
        Instant createdAt,
        Instant readAt
) {
    public static NotificationResponse from(Notification n) {
        return new NotificationResponse(
                n.getId(),
                n.getType(),
                n.getSubject(),
                n.getTransactionReference(),
                n.getReadAt() != null,
                n.getCreatedAt(),
                n.getReadAt()
        );
    }
}