package com.example.notificationservice.kafka.service;

import com.novabank.contracts.constants.KafkaTopics;
import com.novabank.contracts.events.BalanceChangedEvent;
import com.novabank.contracts.events.UserRegisteredEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;

@Service
@Slf4j
@RequiredArgsConstructor
public class NotificationConsumerListener {

    private final NotificationEventHandler handler;

    @KafkaListener(topics = KafkaTopics.USER_REGISTERED, groupId = "notification-group")
    public void onUserRegistered(UserRegisteredEvent event) {
        log.info("Received user registered event");
        handler.handleUserRegistered(event);
    }

    @KafkaListener(topics = KafkaTopics.ACCOUNT_BALANCE_CHANGED, groupId = "notification-group")
    public void onBalanceChanged(BalanceChangedEvent event) {
        log.info("Received balance changed event");
        handler.handleBalanceChanged(event);
    }
}
