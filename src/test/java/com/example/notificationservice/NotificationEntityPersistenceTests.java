package com.example.notificationservice;

import com.example.notificationservice.entity.Notification;
import com.example.notificationservice.enums.NotificationStatus;
import com.example.notificationservice.enums.NotificationType;
import com.example.notificationservice.repository.NotificationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
class NotificationEntityPersistenceTests {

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
    private NotificationRepository notificationRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void persistingNotificationPopulatesCreatedAtAsUtcInstantAndPreservesFields() {
        Instant before = Instant.now().truncatedTo(ChronoUnit.MICROS);

        Notification toSave = Notification.builder()
                .recipientEmail("alice@novabank.local")
                .recipientPhone("+201000000000")
                .type(NotificationType.EMAIL)
                .subject("Credit Alert: [DEP-123]")
                .message("<p>Credited</p>")
                .status(NotificationStatus.SENT)
                .transactionReference("DEP-123")
                .build();

        assertThat(toSave.getCreatedAt()).isNull();

        Notification saved = notificationRepository.saveAndFlush(toSave);
        Instant after = Instant.now().truncatedTo(ChronoUnit.MICROS);

        Notification reloaded = notificationRepository.findById(saved.getId()).orElseThrow();
        assertThat(reloaded.getCreatedAt()).isNotNull();
        assertThat(reloaded.getCreatedAt()).isBetween(before, after);
        assertThat(reloaded.getCreatedAt().toString()).endsWith("Z");
        assertThat(reloaded.getRecipientEmail()).isEqualTo("alice@novabank.local");
        assertThat(reloaded.getTransactionReference()).isEqualTo("DEP-123");
        assertThat(reloaded.getType()).isEqualTo(NotificationType.EMAIL);
        assertThat(reloaded.getStatus()).isEqualTo(NotificationStatus.SENT);

        String dbZoneOffset = jdbcTemplate.queryForObject(
                "SELECT TO_CHAR(created_at AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS.US\"Z\"') FROM notifications WHERE id = ?",
                String.class,
                saved.getId()
        );
        assertThat(dbZoneOffset).endsWith("Z");
    }
}