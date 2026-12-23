package com.example.notificationservice;

import com.example.notificationservice.enums.NotificationStatus;
import com.example.notificationservice.repository.NotificationRepository;
import com.example.notificationservice.service.EmailDeliveryException;
import com.example.notificationservice.service.EmailService;
import com.example.notificationservice.support.PostgresTestSupport;
import com.example.notificationservice.support.TestEvents;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
class Phase2cFailedNotificationPersistenceTests {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        PostgresTestSupport.register(registry);
    }

    @MockitoBean
    private JavaMailSender mailSender;

    @Autowired
    private EmailService emailService;
    @Autowired
    private NotificationRepository notificationRepository;
    @Autowired
    private PlatformTransactionManager txManager;

    @Test
    void failedNotificationSurvivesRollbackOfTheSurroundingTransaction() {
        when(mailSender.createMimeMessage()).thenAnswer(i -> new MimeMessage(Session.getInstance(new Properties())));
        doThrow(new MailSendException("smtp down")).when(mailSender).send(any(MimeMessage.class));
        String ref = "TRF-" + UUID.randomUUID();
        var event = TestEvents.balanceChanged("evt-" + UUID.randomUUID(), "user-" + UUID.randomUUID() + "@example.test",
                "DEBIT", "10.0000", ref);

        AtomicBoolean thrown = new AtomicBoolean(false);
        new TransactionTemplate(txManager).execute(status -> {
            try {
                emailService.sendTransactionAlertEmail(event);
            } catch (EmailDeliveryException e) {
                thrown.set(true);
            }
            status.setRollbackOnly();
            return null;
        });

        assertTrue(thrown.get());
        List<com.example.notificationservice.entity.Notification> rows = notificationRepository.findAll().stream()
                .filter(n -> ref.equals(n.getTransactionReference())).toList();
        assertEquals(1, rows.size());
        assertEquals(NotificationStatus.FAILED, rows.get(0).getStatus());
    }
}
