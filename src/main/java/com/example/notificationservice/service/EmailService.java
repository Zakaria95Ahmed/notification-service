package com.example.notificationservice.service;

import com.novabank.contracts.events.BalanceUpdateEvent;
import com.novabank.contracts.events.UserRegistrationEvent;

public interface EmailService {

    void sendWelcomeEmail(UserRegistrationEvent event);

    void sendTransactionAlertEmail(BalanceUpdateEvent event);
}