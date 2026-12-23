package com.example.notificationservice;

import com.example.notificationservice.idempotency.ProcessedEventStore;
import com.example.notificationservice.kafka.service.InvalidNotificationEventException;
import com.example.notificationservice.kafka.service.NotificationEventHandler;
import com.example.notificationservice.service.EmailService;
import com.example.notificationservice.support.TestEvents;
import com.novabank.contracts.events.BalanceChangedEvent;
import com.novabank.contracts.events.UserRegisteredEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class NotificationEventHandlerTests {

    private ProcessedEventStore store;
    private EmailService emailService;
    private NotificationEventHandler handler;

    @BeforeEach
    void setUp() {
        store = mock(ProcessedEventStore.class);
        emailService = mock(EmailService.class);
        handler = new NotificationEventHandler(store, emailService);
    }

    @Test
    void welcomeEventIsMarkedAndEmailSentOnFirstDelivery() {
        UserRegisteredEvent e = TestEvents.userRegistered("evt-w1", "ada@example.test");
        when(store.markProcessed("evt-w1", NotificationEventHandler.WELCOME_HANDLER)).thenReturn(true);

        handler.handleUserRegistered(e);

        verify(emailService).sendWelcomeEmail(e);
    }

    @Test
    void duplicateWelcomeEventDoesNotSendEmail() {
        UserRegisteredEvent e = TestEvents.userRegistered("evt-w2", "ada@example.test");
        when(store.markProcessed("evt-w2", NotificationEventHandler.WELCOME_HANDLER)).thenReturn(false);

        handler.handleUserRegistered(e);

        verifyNoInteractions(emailService);
    }

    @Test
    void welcomeEventWithBlankEmailIsRejectedBeforeMarking() {
        UserRegisteredEvent e = TestEvents.userRegistered("evt-w3", "");

        assertThrows(InvalidNotificationEventException.class, () -> handler.handleUserRegistered(e));

        verify(store, never()).markProcessed(anyString(), anyString());
        verifyNoInteractions(emailService);
    }

    @Test
    void welcomeEventWithoutEventIdIsRejected() {
        UserRegisteredEvent e = TestEvents.userRegistered(null, "ada@example.test");

        assertThrows(InvalidNotificationEventException.class, () -> handler.handleUserRegistered(e));

        verifyNoInteractions(store);
        verifyNoInteractions(emailService);
    }

    @Test
    void balanceChangedEventIsMarkedAndAlertSentOnFirstDelivery() {
        BalanceChangedEvent e = TestEvents.balanceChanged("evt-a1", "ada@example.test", "CREDIT", "10.0000", "REF-1");
        when(store.markProcessed("evt-a1", NotificationEventHandler.TRANSACTION_ALERT_HANDLER)).thenReturn(true);

        handler.handleBalanceChanged(e);

        verify(emailService).sendTransactionAlertEmail(e);
    }

    @Test
    void duplicateBalanceChangedEventDoesNotSendEmail() {
        BalanceChangedEvent e = TestEvents.balanceChanged("evt-a2", "ada@example.test", "CREDIT", "10.0000", "REF-2");
        when(store.markProcessed("evt-a2", NotificationEventHandler.TRANSACTION_ALERT_HANDLER)).thenReturn(false);

        handler.handleBalanceChanged(e);

        verifyNoInteractions(emailService);
    }

    @Test
    void balanceChangedEventWithoutDirectionIsRejected() {
        BalanceChangedEvent e = TestEvents.balanceChanged("evt-a3", "ada@example.test", null, "10.0000", "REF-3");

        assertThrows(InvalidNotificationEventException.class, () -> handler.handleBalanceChanged(e));

        verifyNoInteractions(store);
        verifyNoInteractions(emailService);
    }

    @Test
    void balanceChangedEventWithBlankOwnerEmailIsMarkedButEmailSkipped() {
        BalanceChangedEvent e = TestEvents.balanceChanged("evt-a4", "", "DEBIT", "10.0000", "REF-4");
        when(store.markProcessed("evt-a4", NotificationEventHandler.TRANSACTION_ALERT_HANDLER)).thenReturn(true);

        handler.handleBalanceChanged(e);

        verify(store).markProcessed("evt-a4", NotificationEventHandler.TRANSACTION_ALERT_HANDLER);
        verifyNoInteractions(emailService);
    }
}
