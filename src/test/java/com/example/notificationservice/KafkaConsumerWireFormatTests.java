package com.example.notificationservice;

import com.example.notificationservice.enums.transaction.Currency;
import com.example.notificationservice.enums.transaction.TransactionDirection;
import com.example.notificationservice.enums.transaction.TransactionStatus;
import com.example.notificationservice.kafka.dto.BalanceUpdateEvent;
import com.example.notificationservice.kafka.dto.UserRegistrationEvent;
import com.example.notificationservice.service.EmailService;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

@SpringBootTest(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.kafka.listener.auto-startup=true"
})
@ActiveProfiles("test")
@EmbeddedKafka(
        topics = {"user-registered-events", "balance-update-notification-events"},
        partitions = 1
)
@Testcontainers
@DirtiesContext
class KafkaConsumerWireFormatTests {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.liquibase.user", postgres::getUsername);
        registry.add("spring.liquibase.password", postgres::getPassword);
        registry.add("spring.liquibase.contexts", () -> "test");
    }

    @Autowired
    private EmbeddedKafkaBroker embeddedKafka;

    @MockitoBean
    private EmailService emailService;

    @Test
    void userRegisteredEventWithProducerTypeIdHeaderDeserializesAndReachesEmailService() throws Exception {
        String rawJson = """
                {
                  "email": "alice@novabank.local",
                  "firstName": "Alice",
                  "lastName": "Smith",
                  "accountNumber": "0010000001",
                  "bankName": "NOVA BANK"
                }
                """;

        sendRaw("user-registered-events", "0010000001", rawJson,
                "com.example.useraccountservice.kafka.dto.UserRegistrationEvent");

        ArgumentCaptor<UserRegistrationEvent> captor = ArgumentCaptor.forClass(UserRegistrationEvent.class);
        verify(emailService, timeout(10_000)).sendWelcomeEmail(captor.capture());

        UserRegistrationEvent received = captor.getValue();
        assertThat(received.getEmail()).isEqualTo("alice@novabank.local");
        assertThat(received.getFirstName()).isEqualTo("Alice");
        assertThat(received.getLastName()).isEqualTo("Smith");
        assertThat(received.getAccountNumber()).isEqualTo("0010000001");
        assertThat(received.getBankName()).isEqualTo("NOVA BANK");
    }

    @Test
    void balanceUpdateEventWithProducerTypeIdHeaderDeserializesAndReachesEmailService() throws Exception {
        String rawJson = """
                {
                  "accountNumber": "0010000001",
                  "amount": 125.50,
                  "transactionDirection": "CREDIT",
                  "transactionStatus": "SUCCESS",
                  "reference": "DEP-WIRE-001",
                  "currency": "EUR",
                  "email": "alice@novabank.local",
                  "firstName": "Alice",
                  "currentBalance": 1125.50,
                  "description": "Wire check"
                }
                """;

        sendRaw("balance-update-notification-events", "0010000001", rawJson,
                "com.example.useraccountservice.kafka.dto.BalanceUpdateEvent");

        ArgumentCaptor<BalanceUpdateEvent> captor = ArgumentCaptor.forClass(BalanceUpdateEvent.class);
        verify(emailService, timeout(10_000)).sendTransactionAlertEmail(captor.capture());

        BalanceUpdateEvent received = captor.getValue();
        assertThat(received.getAccountNumber()).isEqualTo("0010000001");
        assertThat(received.getAmount()).isEqualByComparingTo(new BigDecimal("125.50"));
        assertThat(received.getTransactionDirection()).isEqualTo(TransactionDirection.CREDIT);
        assertThat(received.getTransactionStatus()).isEqualTo(TransactionStatus.SUCCESS);
        assertThat(received.getReference()).isEqualTo("DEP-WIRE-001");
        assertThat(received.getCurrency()).isEqualTo(Currency.EUR);
        assertThat(received.getEmail()).isEqualTo("alice@novabank.local");
        assertThat(received.getFirstName()).isEqualTo("Alice");
        assertThat(received.getCurrentBalance()).isEqualByComparingTo(new BigDecimal("1125.50"));
        assertThat(received.getDescription()).isEqualTo("Wire check");
    }

    @Test
    void malformedJsonMessageDoesNotBlockSubsequentValidMessage() throws Exception {
        sendRaw("balance-update-notification-events", "0010000001", "{not-valid-json",
                "com.example.useraccountservice.kafka.dto.BalanceUpdateEvent");

        String validJson = """
                {
                  "accountNumber": "0010000002",
                  "amount": 10.00,
                  "transactionDirection": "DEBIT",
                  "transactionStatus": "SUCCESS",
                  "reference": "WID-AFTER-POISON-002",
                  "currency": "USD",
                  "email": "bob@novabank.local",
                  "firstName": "Bob",
                  "currentBalance": 490.00
                }
                """;

        sendRaw("balance-update-notification-events", "0010000002", validJson,
                "com.example.useraccountservice.kafka.dto.BalanceUpdateEvent");

        ArgumentCaptor<BalanceUpdateEvent> captor = ArgumentCaptor.forClass(BalanceUpdateEvent.class);
        verify(emailService, timeout(10_000).atLeastOnce()).sendTransactionAlertEmail(captor.capture());

        assertThat(captor.getAllValues())
                .extracting(BalanceUpdateEvent::getReference)
                .contains("WID-AFTER-POISON-002");
    }

    private void sendRaw(String topic, String key, String rawPayload, String typeIdHeader) throws Exception {
        Map<String, Object> props = KafkaTestUtils.producerProps(embeddedKafka);
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class);

        DefaultKafkaProducerFactory<String, byte[]> pf = new DefaultKafkaProducerFactory<>(props);
        try {
            KafkaTemplate<String, byte[]> template = new KafkaTemplate<>(pf);
            ProducerRecord<String, byte[]> record = new ProducerRecord<>(
                    topic,
                    key,
                    rawPayload.getBytes(StandardCharsets.UTF_8)
            );
            record.headers().add(new RecordHeader("__TypeId__", typeIdHeader.getBytes(StandardCharsets.UTF_8)));
            template.send(record).get(10, TimeUnit.SECONDS);
        } finally {
            pf.destroy();
        }
    }
}