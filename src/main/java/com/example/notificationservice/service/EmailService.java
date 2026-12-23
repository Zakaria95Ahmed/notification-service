package com.example.notificationservice.service;

import com.novabank.contracts.events.BalanceChangedEvent;
import com.novabank.contracts.events.UserRegisteredEvent;

public interface EmailService {

    void sendWelcomeEmail(UserRegisteredEvent event);

    void sendTransactionAlertEmail(BalanceChangedEvent event);
}
