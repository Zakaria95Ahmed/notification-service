package com.example.notificationservice;

import com.example.notificationservice.entity.Notification;
import com.example.notificationservice.enums.NotificationStatus;
import com.example.notificationservice.enums.NotificationType;
import com.example.notificationservice.repository.NotificationRepository;
import com.example.notificationservice.service.EmailDeliveryException;
import com.example.notificationservice.service.NotificationRecorder;
import com.example.notificationservice.service.impl.EmailServiceImpl;
import com.example.notificationservice.support.TestEvents;
import com.novabank.contracts.events.BalanceChangedEvent;
import com.novabank.contracts.events.UserRegisteredEvent;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmailServiceImplTests {

    private JavaMailSender mailSender;
    private TemplateEngine templateEngine;
    private NotificationRepository repository;
    private NotificationRecorder recorder;
    private EmailServiceImpl service;

    @BeforeEach
    void setUp() {
        mailSender = mock(JavaMailSender.class);
        templateEngine = mock(TemplateEngine.class);
        repository = mock(NotificationRepository.class);
        recorder = mock(NotificationRecorder.class);
        when(mailSender.createMimeMessage()).thenAnswer(i -> new MimeMessage(Session.getInstance(new Properties())));
        when(templateEngine.process(anyString(), any(Context.class))).thenReturn("<html>ok</html>");
        service = new EmailServiceImpl(mailSender, templateEngine, repository, recorder);
        ReflectionTestUtils.setField(service, "fromEmail", "noreply@novabank.test");
    }

    @Test
    void welcomeEmailIsSentAndSavedAsSent() {
        UserRegisteredEvent event = TestEvents.userRegistered("evt-1", "ada@example.test");

        service.sendWelcomeEmail(event);

        verify(mailSender).send(any(MimeMessage.class));
        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(repository).save(captor.capture());
        Notification saved = captor.getValue();
        assertEquals(NotificationStatus.SENT, saved.getStatus());
        assertEquals(NotificationType.EMAIL, saved.getType());
        assertEquals("ada@example.test", saved.getRecipientEmail());
        assertEquals("Welcome to NOVA BANK Your Account is Ready!", saved.getSubject());
        verify(recorder, never()).saveInNewTransaction(any(Notification.class));
    }

    @Test
    void creditEventUsesCreditTemplateAndFormatsMoney() {
        BalanceChangedEvent event = TestEvents.balanceChanged("evt-2", "ada@example.test", "CREDIT", "25.5000", "DEP-REF-1");

        service.sendTransactionAlertEmail(event);

        ArgumentCaptor<Context> ctx = ArgumentCaptor.forClass(Context.class);
        verify(templateEngine).process(eq("credit-alert"), ctx.capture());
        Context c = ctx.getValue();
        assertEquals("25.50", c.getVariable("amount"));
        assertEquals("125.50", c.getVariable("balance"));
        assertEquals("USD", c.getVariable("currency"));
        assertEquals("Customer", c.getVariable("name"));
        assertEquals("Bank Transaction", c.getVariable("description"));
        assertEquals("DEP-REF-1", c.getVariable("reference"));
        assertEquals("0010000001", c.getVariable("accountNumber"));
        assertEquals("2025-01-01T10:00:00Z", c.getVariable("date"));
        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(repository).save(captor.capture());
        assertEquals("Credit Alert: [DEP-REF-1]", captor.getValue().getSubject());
        assertEquals("DEP-REF-1", captor.getValue().getTransactionReference());
        assertEquals(NotificationStatus.SENT, captor.getValue().getStatus());
    }

    @Test
    void debitEventUsesDebitTemplate() {
        BalanceChangedEvent event = TestEvents.balanceChanged("evt-3", "ada@example.test", "DEBIT", "1000.0000", "WID-REF-1");

        service.sendTransactionAlertEmail(event);

        ArgumentCaptor<Context> ctx = ArgumentCaptor.forClass(Context.class);
        verify(templateEngine).process(eq("debit-alert"), ctx.capture());
        assertEquals("1000.00", ctx.getValue().getVariable("amount"));
        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(repository).save(captor.capture());
        assertEquals("Debit Alert: [WID-REF-1]", captor.getValue().getSubject());
    }

    @Test
    void smtpFailureRecordsFailedInNewTransactionAndThrowsDeliveryException() {
        BalanceChangedEvent event = TestEvents.balanceChanged("evt-4", "ada@example.test", "CREDIT", "10.0000", "DEP-REF-4");
        doThrow(new MailSendException("smtp down")).when(mailSender).send(any(MimeMessage.class));

        assertThrows(EmailDeliveryException.class, () -> service.sendTransactionAlertEmail(event));

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(recorder).saveInNewTransaction(captor.capture());
        assertEquals(NotificationStatus.FAILED, captor.getValue().getStatus());
        assertEquals("DEP-REF-4", captor.getValue().getTransactionReference());
        assertEquals("Transaction Alert Error", captor.getValue().getSubject());
        verify(repository, never()).save(any(Notification.class));
    }

    @Test
    void missingCurrencyFallsBackToUsd() {
        BalanceChangedEvent event = TestEvents.balanceChanged("evt-5", "ada@example.test", "CREDIT", "3.1000", "DEP-REF-5", null);

        service.sendTransactionAlertEmail(event);

        ArgumentCaptor<Context> ctx = ArgumentCaptor.forClass(Context.class);
        verify(templateEngine).process(eq("credit-alert"), ctx.capture());
        assertEquals("USD", ctx.getValue().getVariable("currency"));
        assertEquals("3.10", ctx.getValue().getVariable("amount"));
    }
}
