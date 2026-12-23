package com.example.notificationservice.service;

/**
 * Thrown when an email could not be delivered. Deliberately carries no cause and no PII
 * so that it can be logged and retried safely by the Kafka error handler.
 */
public class EmailDeliveryException extends RuntimeException {

    public EmailDeliveryException(String message) {
        super(message);
    }
}
