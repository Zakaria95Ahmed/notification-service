package com.example.notificationservice.service.impl;

import com.example.notificationservice.entity.Notification;
import com.example.notificationservice.enums.NotificationStatus;
import com.example.notificationservice.enums.NotificationType;
import com.example.notificationservice.enums.transaction.TransactionDirection;
import com.example.notificationservice.kafka.dto.BalanceUpdateEvent;
import com.example.notificationservice.kafka.dto.UserRegistrationEvent;
import com.example.notificationservice.repository.NotificationRepository;
import com.example.notificationservice.service.EmailService;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Service
@RequiredArgsConstructor
@Slf4j
public class EmailServiceImpl implements EmailService {

    private static final String DEFAULT_BANK_NAME = "NOVA BANK";
    private static final String DEFAULT_CURRENCY = "USD";
    private static final String DEFAULT_DESCRIPTION = "Bank Transaction";

    private final JavaMailSender mailSender;
    private final TemplateEngine templateEngine;
    private final NotificationRepository notificationRepository;

    @Value("${spring.mail.username}")
    private String fromEmail;

    @Override
    public void sendWelcomeEmail(UserRegistrationEvent event) {
        String bankName = (event.getBankName() != null && !event.getBankName().isBlank())
                ? event.getBankName()
                : DEFAULT_BANK_NAME;
        // KI-36: fixed missing space between bankName and "Your Account is Ready!"
        String subject = "Welcome to " + bankName + " Your Account is Ready!";

        try {
            Context context = new Context();
            context.setVariable("firstName", event.getFirstName());
            context.setVariable("lastName", event.getLastName());
            context.setVariable("email", event.getEmail());
            context.setVariable("accountNumber", event.getAccountNumber());
            context.setVariable("bankName", bankName);

            String htmlEmailTemplate = templateEngine.process("welcome-email", context);

            Notification notificationToSave = Notification.builder()
                    .recipientEmail(event.getEmail())
                    .type(NotificationType.EMAIL)
                    .subject(subject)
                    .message(htmlEmailTemplate)
                    .status(NotificationStatus.SENT)
                    .build();

            // KI-45: send-then-save order intentionally preserved in Phase 0a (revisited in Phase 2)
            sendEmailOut(event.getEmail(), subject, htmlEmailTemplate);

            notificationRepository.save(notificationToSave);
            log.info("Welcome email sent successfully");

        } catch (Exception e) {
            // KI-40: log at error level with errorType only (no PII, no e.getMessage())
            log.error("Failed to send welcome email (errorType={})", e.getClass().getSimpleName());

            // KI-37: fixed typo ("Failed ti" -> "Failed to")
            Notification notificationToSave = Notification.builder()
                    .recipientEmail(event.getEmail())
                    .type(NotificationType.EMAIL)
                    .subject(subject)
                    .message("Failed to send email out")
                    .status(NotificationStatus.FAILED)
                    .build();

            notificationRepository.save(notificationToSave);

            // KI-43: rethrow preserved as in original
            throw new RuntimeException("Failed to send welcome email", e);
        }
    }

    @Override
    public void sendTransactionAlertEmail(BalanceUpdateEvent event) {
        try {
            // KI-35: use event currency with USD fallback when null
            String currency = event.getCurrency() != null ? event.getCurrency().name() : DEFAULT_CURRENCY;
            String description = event.getDescription() != null ? event.getDescription() : DEFAULT_DESCRIPTION;
            // KI-39: explicit UTC timestamp instead of LocalDateTime.now().toString()
            String utcDate = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();

            Context context = new Context();
            context.setVariable("name", event.getFirstName());
            context.setVariable("bankName", DEFAULT_BANK_NAME);
            context.setVariable("amount", event.getAmount());
            context.setVariable("currency", currency);
            context.setVariable("reference", event.getReference());
            context.setVariable("accountNumber", event.getAccountNumber());
            context.setVariable("description", description);
            context.setVariable("date", utcDate);
            context.setVariable("balance", event.getCurrentBalance());

            String templateName;
            String subject;

            // KI-44: original direction dispatch and lack of FAILED status filtering preserved in Phase 0a
            if (TransactionDirection.CREDIT.equals(event.getTransactionDirection())) {
                templateName = "credit-alert";
                subject = "Credit Alert: [" + event.getReference() + "]";
            } else {
                templateName = "debit-alert";
                subject = "Debit Alert: [" + event.getReference() + "]";
            }

            String htmlEmailTemplate = templateEngine.process(templateName, context);

            // KI-38: persist transactionReference on SENT record
            Notification notificationToSave = Notification.builder()
                    .recipientEmail(event.getEmail())
                    .type(NotificationType.EMAIL)
                    .subject(subject)
                    .message(htmlEmailTemplate)
                    .status(NotificationStatus.SENT)
                    .transactionReference(event.getReference())
                    .build();

            // KI-45: send-then-save order intentionally preserved in Phase 0a
            sendEmailOut(event.getEmail(), subject, htmlEmailTemplate);

            notificationRepository.save(notificationToSave);
            // KI-40: log reference only, no PII
            log.info("Transaction alert email sent successfully (reference={})", event.getReference());

        } catch (Exception ex) {
            // KI-40: log at error level with reference and errorType only (no email/PII, no ex.getMessage())
            log.error("Failed to send transaction alert email (reference={}, errorType={})",
                    event.getReference(), ex.getClass().getSimpleName());

            // KI-37 & KI-38: fixed literal "{}" in stored message + populate transactionReference on FAILED record
            Notification errorNotificationToSave = Notification.builder()
                    .recipientEmail(event.getEmail())
                    .type(NotificationType.EMAIL)
                    .subject("Transaction Alert Error")
                    .message("Failed to send transaction email for ref: " + event.getReference())
                    .status(NotificationStatus.FAILED)
                    .transactionReference(event.getReference())
                    .build();

            notificationRepository.save(errorNotificationToSave);

            // KI-43: rethrow preserved as in original
            throw new RuntimeException("Failed to send transaction alert email", ex);
        }
    }

    private void sendEmailOut(String recipientEmail, String subject, String emailTemplate) throws MessagingException {
        MimeMessage mimeMessage = mailSender.createMimeMessage();

        MimeMessageHelper helper = new MimeMessageHelper(
                mimeMessage,
                true,
                "UTF-8"
        );
        helper.setFrom(fromEmail);
        helper.setTo(recipientEmail);
        helper.setSubject(subject);
        helper.setText(emailTemplate, true);

        mailSender.send(mimeMessage);
    }
}