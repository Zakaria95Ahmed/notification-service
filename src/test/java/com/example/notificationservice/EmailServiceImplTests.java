package com.example.notificationservice;

import com.example.notificationservice.entity.Notification;
import com.example.notificationservice.enums.NotificationStatus;
import com.example.notificationservice.enums.NotificationType;
import com.example.notificationservice.enums.transaction.Currency;
import com.example.notificationservice.enums.transaction.TransactionDirection;
import com.example.notificationservice.enums.transaction.TransactionStatus;
import com.example.notificationservice.kafka.dto.BalanceUpdateEvent;
import com.example.notificationservice.kafka.dto.UserRegistrationEvent;
import com.example.notificationservice.repository.NotificationRepository;
import com.example.notificationservice.service.impl.EmailServiceImpl;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.math.BigDecimal;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class EmailServiceImplTests {

    @Mock
    private JavaMailSender mailSender;

    @Mock
    private TemplateEngine templateEngine;

    @Mock
    private NotificationRepository notificationRepository;

    private EmailServiceImpl emailService;

    @BeforeEach
    void setUp() {
        emailService = new EmailServiceImpl(mailSender, templateEngine, notificationRepository);
        ReflectionTestUtils.setField(emailService, "fromEmail", "noreply@novabank.test");
    }

    @Test
    void sendWelcomeEmailSuccessSendsHtmlSavesSentNotificationAndUsesSpacedSubject() {
        UserRegistrationEvent event = UserRegistrationEvent.builder()
                .email("alice@novabank.local")
                .firstName("Alice")
                .lastName("Smith")
                .accountNumber("0010000001")
                .build();

        assertThat(event.getBankName()).isEqualTo("NOVA BANK");

        when(templateEngine.process(eq("welcome-email"), any(Context.class))).thenReturn("<html>welcome</html>");
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));

        emailService.sendWelcomeEmail(event);

        verify(mailSender).send(any(MimeMessage.class));

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(captor.capture());
        Notification saved = captor.getValue();

        assertThat(saved.getRecipientEmail()).isEqualTo("alice@novabank.local");
        assertThat(saved.getType()).isEqualTo(NotificationType.EMAIL);
        assertThat(saved.getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(saved.getSubject()).isEqualTo("Welcome to NOVA BANK Your Account is Ready!");
        assertThat(saved.getMessage()).isEqualTo("<html>welcome</html>");
    }

    @Test
    void sendWelcomeEmailFailureSavesFailedNotificationWithoutTypoLogsWithoutPiiAndThrowsRuntimeException(CapturedOutput output) {
        UserRegistrationEvent event = UserRegistrationEvent.builder()
                .email("secret-user@novabank.local")
                .firstName("SecretName")
                .lastName("SecretLast")
                .accountNumber("0010000001")
                .build();

        when(templateEngine.process(eq("welcome-email"), any(Context.class))).thenReturn("<html>welcome</html>");
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        doThrow(new MailSendException("SMTP_AUTH_SECRET_DETAILS")).when(mailSender).send(any(MimeMessage.class));

        assertThatThrownBy(() -> emailService.sendWelcomeEmail(event))
                .isInstanceOf(RuntimeException.class);

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(captor.capture());
        Notification saved = captor.getValue();

        assertThat(saved.getStatus()).isEqualTo(NotificationStatus.FAILED);
        assertThat(saved.getSubject()).isEqualTo("Welcome to NOVA BANK Your Account is Ready!");
        assertThat(saved.getMessage()).isEqualTo("Failed to send email out");

        String logs = output.getOut();
        assertThat(logs)
                .contains("errorType=MailSendException")
                .doesNotContain("secret-user@novabank.local")
                .doesNotContain("SecretName")
                .doesNotContain("SMTP_AUTH_SECRET_DETAILS");
    }

    @Test
    void sendTransactionAlertCreditUsesCreditTemplateEventCurrencyUtcDateReferenceAndSavesSent() {
        BalanceUpdateEvent event = BalanceUpdateEvent.builder()
                .accountNumber("0010000001")
                .amount(new BigDecimal("250.50"))
                .currency(Currency.EUR)
                .transactionDirection(TransactionDirection.CREDIT)
                .transactionStatus(TransactionStatus.SUCCESS)
                .reference("DEP-REF-001")
                .email("alice@novabank.local")
                .firstName("Alice")
                .currentBalance(new BigDecimal("1250.50"))
                .description("Salary")
                .build();

        ArgumentCaptor<Context> contextCaptor = ArgumentCaptor.forClass(Context.class);
        when(templateEngine.process(eq("credit-alert"), contextCaptor.capture())).thenReturn("<html>credit</html>");
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));

        emailService.sendTransactionAlertEmail(event);

        Context ctx = contextCaptor.getValue();
        assertThat(ctx.getVariable("currency")).isEqualTo("EUR");
        assertThat(ctx.getVariable("description")).isEqualTo("Salary");
        assertThat(String.valueOf(ctx.getVariable("date"))).endsWith("Z");

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(captor.capture());
        Notification saved = captor.getValue();

        assertThat(saved.getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(saved.getSubject()).isEqualTo("Credit Alert: [DEP-REF-001]");
        assertThat(saved.getTransactionReference()).isEqualTo("DEP-REF-001");
    }

    @Test
    void sendTransactionAlertDebitUsesDebitTemplateFallbacksToUsdAndDefaultDescriptionWhenNull() {
        BalanceUpdateEvent event = BalanceUpdateEvent.builder()
                .accountNumber("0010000001")
                .amount(new BigDecimal("40.00"))
                .currency(null)
                .transactionDirection(TransactionDirection.DEBIT)
                .transactionStatus(TransactionStatus.SUCCESS)
                .reference("WID-REF-002")
                .email("alice@novabank.local")
                .firstName("Alice")
                .currentBalance(new BigDecimal("960.00"))
                .description(null)
                .build();

        ArgumentCaptor<Context> contextCaptor = ArgumentCaptor.forClass(Context.class);
        when(templateEngine.process(eq("debit-alert"), contextCaptor.capture())).thenReturn("<html>debit</html>");
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));

        emailService.sendTransactionAlertEmail(event);

        Context ctx = contextCaptor.getValue();
        assertThat(ctx.getVariable("currency")).isEqualTo("USD");
        assertThat(ctx.getVariable("description")).isEqualTo("Bank Transaction");

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(captor.capture());
        Notification saved = captor.getValue();

        assertThat(saved.getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(saved.getSubject()).isEqualTo("Debit Alert: [WID-REF-002]");
        assertThat(saved.getTransactionReference()).isEqualTo("WID-REF-002");
    }

    @Test
    void sendTransactionAlertFailureSavesFailedNotificationWithReferenceAndFixedMessageLogsWithoutPiiAndThrowsRuntimeException(CapturedOutput output) {
        BalanceUpdateEvent event = BalanceUpdateEvent.builder()
                .accountNumber("0010000001")
                .amount(new BigDecimal("99.99"))
                .currency(Currency.NGN)
                .transactionDirection(TransactionDirection.DEBIT)
                .transactionStatus(TransactionStatus.SUCCESS)
                .reference("WID-FAIL-003")
                .email("pii-email@novabank.local")
                .firstName("PiiName")
                .currentBalance(new BigDecimal("888.88"))
                .build();

        when(templateEngine.process(eq("debit-alert"), any(Context.class))).thenReturn("<html>debit</html>");
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        doThrow(new MailSendException("INTERNAL_SMTP_ERROR_MSG")).when(mailSender).send(any(MimeMessage.class));

        assertThatThrownBy(() -> emailService.sendTransactionAlertEmail(event))
                .isInstanceOf(RuntimeException.class);

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(captor.capture());
        Notification saved = captor.getValue();

        assertThat(saved.getStatus()).isEqualTo(NotificationStatus.FAILED);
        assertThat(saved.getSubject()).isEqualTo("Transaction Alert Error");
        assertThat(saved.getTransactionReference()).isEqualTo("WID-FAIL-003");
        assertThat(saved.getMessage()).isEqualTo("Failed to send transaction email for ref: WID-FAIL-003");
        assertThat(saved.getMessage()).doesNotContain("{}");

        String logs = output.getOut();
        assertThat(logs)
                .contains("reference=WID-FAIL-003")
                .contains("errorType=MailSendException")
                .doesNotContain("pii-email@novabank.local")
                .doesNotContain("PiiName")
                .doesNotContain("99.99")
                .doesNotContain("888.88")
                .doesNotContain("INTERNAL_SMTP_ERROR_MSG");
    }
}