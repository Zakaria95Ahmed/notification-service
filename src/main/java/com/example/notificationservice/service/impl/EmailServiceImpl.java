package com.example.notificationservice.service.impl;

import com.example.notificationservice.entity.Notification;
import com.example.notificationservice.enums.NotificationStatus;
import com.example.notificationservice.enums.NotificationType;
import com.example.notificationservice.repository.NotificationRepository;
import com.example.notificationservice.service.EmailDeliveryException;
import com.example.notificationservice.service.EmailService;
import com.example.notificationservice.service.NotificationRecorder;
import com.novabank.contracts.enums.TransactionDirection;
import com.novabank.contracts.events.BalanceChangedEvent;
import com.novabank.contracts.events.UserRegisteredEvent;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Service
@RequiredArgsConstructor
@Slf4j
public class EmailServiceImpl implements EmailService {

    private static final String DEFAULT_BANK_NAME = "NOVA BANK";
    private static final String DEFAULT_CURRENCY = "USD";
    private static final String DEFAULT_DESCRIPTION = "Bank Transaction";
    private static final String DEFAULT_CUSTOMER_NAME = "Customer";

    private final JavaMailSender mailSender;
    private final TemplateEngine templateEngine;
    private final NotificationRepository notificationRepository;
    private final NotificationRecorder notificationRecorder;

    @Value("${spring.mail.username}")
    private String fromEmail;

    @Override
    public void sendWelcomeEmail(UserRegisteredEvent event) {
        String bankName = (event.getBankName() != null && !event.getBankName().isBlank())
                ? event.getBankName()
                : DEFAULT_BANK_NAME;
        String subject = "Welcome to " + bankName + " Your Account is Ready!";
        String html;
        try {
            Context context = new Context();
            context.setVariable("firstName", event.getFirstName());
            context.setVariable("lastName", event.getLastName());
            context.setVariable("email", event.getEmail());
            context.setVariable("accountNumber", event.getAccountNumber());
            context.setVariable("bankName", bankName);
            html = templateEngine.process("welcome-email", context);
            sendEmailOut(event.getEmail(), subject, html);
        } catch (Exception e) {
            log.error("Failed to send welcome email (errorType={})", e.getClass().getSimpleName());
            notificationRecorder.saveInNewTransaction(Notification.builder()
                    .recipientEmail(event.getEmail())
                    .type(NotificationType.EMAIL)
                    .subject(subject)
                    .message("Failed to send email out")
                    .status(NotificationStatus.FAILED)
                    .build());
            throw new EmailDeliveryException("Failed to send welcome email");
        }
        notificationRepository.save(Notification.builder()
                .recipientEmail(event.getEmail())
                .type(NotificationType.EMAIL)
                .subject(subject)
                .message(html)
                .status(NotificationStatus.SENT)
                .build());
        log.info("Welcome email sent successfully");
    }

    @Override
    public void sendTransactionAlertEmail(BalanceChangedEvent event) {
        String reference = event.getTransactionReference();
        String subject;
        String html;
        try {
            String currency = event.getCurrency() != null ? event.getCurrency().name() : DEFAULT_CURRENCY;
            Instant when = event.getOccurredAt() != null ? event.getOccurredAt() : Instant.now();
            String utcDate = when.truncatedTo(ChronoUnit.SECONDS).toString();

            Context context = new Context();
            context.setVariable("name", DEFAULT_CUSTOMER_NAME);
            context.setVariable("bankName", DEFAULT_BANK_NAME);
            context.setVariable("amount", formatMoney(event.getAmount()));
            context.setVariable("currency", currency);
            context.setVariable("reference", reference);
            context.setVariable("accountNumber", event.getAccountNumber());
            context.setVariable("description", DEFAULT_DESCRIPTION);
            context.setVariable("date", utcDate);
            context.setVariable("balance", formatMoney(event.getBalanceAfter()));

            String templateName;
            if (TransactionDirection.CREDIT.equals(event.getDirection())) {
                templateName = "credit-alert";
                subject = "Credit Alert: [" + reference + "]";
            } else {
                templateName = "debit-alert";
                subject = "Debit Alert: [" + reference + "]";
            }
            html = templateEngine.process(templateName, context);
            sendEmailOut(event.getOwnerEmail(), subject, html);
        } catch (Exception ex) {
            log.error("Failed to send transaction alert email (reference={}, errorType={})",
                    reference, ex.getClass().getSimpleName());
            notificationRecorder.saveInNewTransaction(Notification.builder()
                    .recipientEmail(event.getOwnerEmail())
                    .type(NotificationType.EMAIL)
                    .subject("Transaction Alert Error")
                    .message("Failed to send transaction email for ref: " + reference)
                    .status(NotificationStatus.FAILED)
                    .transactionReference(reference)
                    .build());
            throw new EmailDeliveryException("Failed to send transaction alert email");
        }
        notificationRepository.save(Notification.builder()
                .recipientEmail(event.getOwnerEmail())
                .type(NotificationType.EMAIL)
                .subject(subject)
                .message(html)
                .status(NotificationStatus.SENT)
                .transactionReference(reference)
                .build());
        log.info("Transaction alert email sent successfully (reference={})", reference);
    }

    static String formatMoney(BigDecimal value) {
        if (value == null) {
            return "";
        }
        BigDecimal s = value.stripTrailingZeros();
        if (s.scale() < 2) {
            s = s.setScale(2);
        }
        return s.toPlainString();
    }

    private void sendEmailOut(String recipientEmail, String subject, String emailTemplate) throws MessagingException {
        MimeMessage mimeMessage = mailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, "UTF-8");
        helper.setFrom(fromEmail);
        helper.setTo(recipientEmail);
        helper.setSubject(subject);
        helper.setText(emailTemplate, true);
        mailSender.send(mimeMessage);
    }
}
