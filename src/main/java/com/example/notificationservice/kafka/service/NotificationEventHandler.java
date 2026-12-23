package com.example.notificationservice.kafka.service;

import com.example.notificationservice.idempotency.ProcessedEventStore;
import com.example.notificationservice.service.EmailService;
import com.novabank.contracts.events.BalanceChangedEvent;
import com.novabank.contracts.events.UserRegisteredEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
@RequiredArgsConstructor
public class NotificationEventHandler {

    public static final String WELCOME_HANDLER = "notification.welcome-email";
    public static final String TRANSACTION_ALERT_HANDLER = "notification.transaction-alert";

    private final ProcessedEventStore processedEventStore;
    private final EmailService emailService;

    @Transactional
    public void handleUserRegistered(UserRegisteredEvent event) {
        if (event == null) {
            throw new InvalidNotificationEventException("UserRegisteredEvent is null");
        }
        String eventId = requireEventId(event.getEventId());
        if (isBlank(event.getEmail())) {
            throw new InvalidNotificationEventException("UserRegisteredEvent has no email (eventId=" + eventId + ")");
        }
        if (!processedEventStore.markProcessed(eventId, WELCOME_HANDLER)) {
            log.info("Duplicate user registered event ignored (eventId={})", eventId);
            return;
        }
        emailService.sendWelcomeEmail(event);
    }

    @Transactional
    public void handleBalanceChanged(BalanceChangedEvent event) {
        if (event == null) {
            throw new InvalidNotificationEventException("BalanceChangedEvent is null");
        }
        String eventId = requireEventId(event.getEventId());
        if (event.getDirection() == null) {
            throw new InvalidNotificationEventException("BalanceChangedEvent has no direction (eventId=" + eventId + ")");
        }
        if (event.getAmount() == null) {
            throw new InvalidNotificationEventException("BalanceChangedEvent has no amount (eventId=" + eventId + ")");
        }
        if (!processedEventStore.markProcessed(eventId, TRANSACTION_ALERT_HANDLER)) {
            log.info("Duplicate balance changed event ignored (eventId={})", eventId);
            return;
        }
        if (isBlank(event.getOwnerEmail())) {
            log.warn("Balance changed event has no owner email; email skipped (eventId={}, reference={})",
                    eventId, event.getTransactionReference());
            return;
        }
        emailService.sendTransactionAlertEmail(event);
    }

    private static String requireEventId(Object rawId) {
        String id = rawId == null ? null : String.valueOf(rawId);
        if (id == null || id.isBlank()) {
            throw new InvalidNotificationEventException("Event has no eventId");
        }
        if (id.length() > 64) {
            throw new InvalidNotificationEventException("eventId is longer than 64 characters");
        }
        return id;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
