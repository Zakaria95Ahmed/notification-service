package com.example.notificationservice;

import com.example.notificationservice.kafka.dto.BalanceUpdateEvent;
import com.example.notificationservice.kafka.dto.UserRegistrationEvent;
import com.example.notificationservice.kafka.service.NotificationConsumerListener;
import com.example.notificationservice.service.EmailService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;

@ExtendWith(OutputCaptureExtension.class)
class NotificationConsumerListenerTests {

    @Test
    void userRegisteredListenerSwallowsEmailServiceExceptionAndLogsErrorTypeWithoutPii(CapturedOutput output) {
        EmailService emailService = Mockito.mock(EmailService.class);
        NotificationConsumerListener listener = new NotificationConsumerListener(emailService);

        UserRegistrationEvent event = UserRegistrationEvent.builder()
                .email("hidden@novabank.local")
                .firstName("HiddenUser")
                .accountNumber("0010000001")
                .build();

        doThrow(new IllegalStateException("SECRET_EXCEPTION_TEXT"))
                .when(emailService).sendWelcomeEmail(event);

        assertThatCode(() -> listener.consumerUserRegisteredEvent(event)).doesNotThrowAnyException();

        String logs = output.getOut();
        assertThat(logs)
                .contains("errorType=IllegalStateException")
                .doesNotContain("hidden@novabank.local")
                .doesNotContain("HiddenUser")
                .doesNotContain("SECRET_EXCEPTION_TEXT");
    }

    @Test
    void balanceUpdateListenerSwallowsEmailServiceExceptionAndLogsReferenceAndErrorTypeWithoutPii(CapturedOutput output) {
        EmailService emailService = Mockito.mock(EmailService.class);
        NotificationConsumerListener listener = new NotificationConsumerListener(emailService);

        BalanceUpdateEvent event = BalanceUpdateEvent.builder()
                .reference("TRF-SWALLOW-001")
                .email("hidden2@novabank.local")
                .amount(new BigDecimal("123.45"))
                .build();

        doThrow(new RuntimeException("SENSITIVE_CAUSE"))
                .when(emailService).sendTransactionAlertEmail(event);

        assertThatCode(() -> listener.consumerBalanceUpdateEvent(event)).doesNotThrowAnyException();

        String logs = output.getOut();
        assertThat(logs)
                .contains("reference=TRF-SWALLOW-001")
                .contains("errorType=RuntimeException")
                .doesNotContain("hidden2@novabank.local")
                .doesNotContain("123.45")
                .doesNotContain("SENSITIVE_CAUSE");
    }
}