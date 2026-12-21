package com.example.notificationservice;

import com.example.notificationservice.kafka.service.NotificationConsumerListener;
import com.example.notificationservice.service.EmailService;
import com.novabank.contracts.enums.TransactionDirection;
import com.novabank.contracts.events.BalanceUpdateEvent;
import com.novabank.contracts.events.UserRegistrationEvent;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

/**
 * Lightweight EmbeddedKafka consumer test using actual application.properties + real NotificationConsumerListener.
 * Isolates EmailService via @MockitoBean -> requires neither PostgreSQL nor SMTP.
 */
@SpringJUnitConfig(classes = NotificationConsumerEmbeddedKafkaTests.KafkaConsumerTestConfig.class)
@EmbeddedKafka(
        topics = {"user-registered-events", "balance-update-notification-events"},
        partitions = 1
)
@TestPropertySource(
        locations = "classpath:application.properties",
        properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}"
)
@DirtiesContext
class NotificationConsumerEmbeddedKafkaTests {

    private static final String USER_REGISTERED_TOPIC = "user-registered-events";
    private static final String BALANCE_UPDATE_NOTIFICATION_TOPIC = "balance-update-notification-events";

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration(KafkaAutoConfiguration.class)
    static class KafkaConsumerTestConfig {

        @Bean
        NotificationConsumerListener notificationConsumerListener(EmailService emailService) {
            return new NotificationConsumerListener(emailService);
        }
    }

    @Autowired
    @SuppressWarnings("SpringJavaInjectionPointsAutowiringInspection")
    private EmbeddedKafkaBroker embeddedKafka;

    @Autowired
    @SuppressWarnings("SpringJavaInjectionPointsAutowiringInspection")
    private KafkaListenerEndpointRegistry kafkaListenerEndpointRegistry;

    @MockitoBean
    private EmailService emailService;

    @BeforeEach
    void waitForListenerAssignment() {
        for (MessageListenerContainer container : kafkaListenerEndpointRegistry.getListenerContainers()) {
            ContainerTestUtils.waitForAssignment(container, embeddedKafka.getPartitionsPerTopic());
        }
    }

    @Test
    void userRegisteredEventFromUserAccountFormatDeserializesIntoContractsDtoAndReachesListener() throws Exception {
        String accountNumber = "00" + UUID.randomUUID().toString().substring(0, 8);
        // Exact JSON structure produced by user-account-service (AuthServiceImpl -> AccountEventPublisher)
        String rawJson = """
                {
                  "email": "alice@novabank.local",
                  "firstName": "Alice",
                  "lastName": "Smith",
                  "accountNumber": "%s",
                  "bankName": "NOVA BANK"
                }
                """.formatted(accountNumber);

        sendRaw(USER_REGISTERED_TOPIC, "alice@novabank.local", rawJson, "userRegistered");

        ArgumentCaptor<UserRegistrationEvent> captor = ArgumentCaptor.forClass(UserRegistrationEvent.class);
        verify(emailService, timeout(10_000)).sendWelcomeEmail(captor.capture());

        UserRegistrationEvent received = captor.getValue();
        assertThat(received).isExactlyInstanceOf(UserRegistrationEvent.class);
        assertThat(received.getEmail()).isEqualTo("alice@novabank.local");
        assertThat(received.getFirstName()).isEqualTo("Alice");
        assertThat(received.getLastName()).isEqualTo("Smith");
        assertThat(received.getAccountNumber()).isEqualTo(accountNumber);
        assertThat(received.getBankName()).isEqualTo("NOVA BANK");
    }

    @Test
    void balanceUpdateEventFromUserAccountFormatDeserializesIntoContractsDtoAndReachesListener() throws Exception {
        String reference = "DEP-" + UUID.randomUUID();
        // Exact JSON structure produced by user-account-service (AccountBalanceConsumer -> AccountEventPublisher, KI-66)
        String rawJson = """
                {
                  "accountNumber": "0010000002",
                  "amount": 125.50,
                  "transactionDirection": "CREDIT",
                  "reference": "%s",
                  "email": "bob@novabank.local",
                  "firstName": "Bob",
                  "currentBalance": 625.5000,
                  "description": "Salary"
                }
                """.formatted(reference);

        sendRaw(BALANCE_UPDATE_NOTIFICATION_TOPIC, "bob@novabank.local", rawJson, "balanceUpdate");

        ArgumentCaptor<BalanceUpdateEvent> captor = ArgumentCaptor.forClass(BalanceUpdateEvent.class);
        verify(emailService, timeout(10_000)).sendTransactionAlertEmail(captor.capture());

        BalanceUpdateEvent received = captor.getValue();
        assertThat(received).isExactlyInstanceOf(BalanceUpdateEvent.class);
        assertThat(received.getAccountNumber()).isEqualTo("0010000002");
        assertThat(received.getAmount()).isEqualByComparingTo(new BigDecimal("125.50"));
        assertThat(received.getTransactionDirection()).isEqualTo(TransactionDirection.CREDIT);
        assertThat(received.getReference()).isEqualTo(reference);
        assertThat(received.getEmail()).isEqualTo("bob@novabank.local");
        assertThat(received.getFirstName()).isEqualTo("Bob");
        assertThat(received.getCurrentBalance()).isEqualByComparingTo(new BigDecimal("625.5000"));
        assertThat(received.getDescription()).isEqualTo("Salary");
        assertThat(received.getCurrency()).isNull();
        assertThat(received.getTransactionStatus()).isNull();
    }

    private void sendRaw(String topic, String key, String rawPayload, String typeIdHeader) throws Exception {
        Map<String, Object> props = new HashMap<>();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, embeddedKafka.getBrokersAsString());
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