package com.example.notificationservice.kafka.service;

/** Non-retryable: the event is structurally invalid and goes straight to the DLT. */
public class InvalidNotificationEventException extends RuntimeException {

    public InvalidNotificationEventException(String message) {
        super(message);
    }
}
