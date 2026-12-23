package com.example.notificationservice;

import com.example.notificationservice.enums.NotificationStatus;
import com.example.notificationservice.enums.NotificationType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
class LiquibaseProdContextTests {

    private static final String INSERT_SQL = """
            INSERT INTO notifications (
                recipient_email, recipient_phone, type, subject, message, status, transaction_reference, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """;

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.liquibase.user", postgres::getUsername);
        registry.add("spring.liquibase.password", postgres::getPassword);
        // Do NOT override spring.liquibase.contexts -> exercises default 'prod' context
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void prodContextAppliesSchemaWithoutSeedDataAndValidatesHibernate() {
        List<String> executedIds = jdbcTemplate.queryForList(
                "SELECT id FROM databasechangelog",
                String.class
        );
        assertThat(executedIds).contains("2025-01-001-create-notifications-table");

        Integer devOrTestContextRows = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*) FROM databasechangelog
                WHERE LOWER(COALESCE(contexts, '')) LIKE '%dev%'
                   OR LOWER(COALESCE(contexts, '')) LIKE '%test%'
                """,
                Integer.class
        );
        assertThat(devOrTestContextRows).isZero();

        List<String> columns = jdbcTemplate.queryForList(
                """
                SELECT column_name FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'notifications'
                """,
                String.class
        );
        assertThat(columns).containsExactlyInAnyOrder(
                "id",
                "recipient_email",
                "recipient_phone",
                "type",
                "subject",
                "message",
                "status",
                "transaction_reference",
                "created_at", "read_at"
        );

        List<String> indexes = jdbcTemplate.queryForList(
                """
                SELECT indexname FROM pg_indexes
                WHERE schemaname = 'public' AND tablename = 'notifications'
                """,
                String.class
        );
        assertThat(indexes).contains(
                "idx_notifications_recipient_email",
                "idx_notifications_transaction_reference"
        );
    }

    @Test
    void enumCheckConstraintsAcceptValidValuesAndRejectInvalidValues() {
        Timestamp now = Timestamp.from(Instant.now());

        for (NotificationType type : NotificationType.values()) {
            assertThat(jdbcTemplate.update(
                    INSERT_SQL, "u@novabank.local", null, type.name(), "subj", "msg", "SENT", "REF-1", now
            )).isEqualTo(1);
        }
        for (NotificationStatus status : NotificationStatus.values()) {
            assertThat(jdbcTemplate.update(
                    INSERT_SQL, "u@novabank.local", null, "EMAIL", "subj", "msg", status.name(), "REF-2", now
            )).isEqualTo(1);
        }

        assertThatThrownBy(() -> jdbcTemplate.update(
                INSERT_SQL, "u@novabank.local", null, "PUSH", "subj", "msg", "SENT", "REF-3", now
        )).isInstanceOf(DataIntegrityViolationException.class);

        assertThatThrownBy(() -> jdbcTemplate.update(
                INSERT_SQL, "u@novabank.local", null, "EMAIL", "subj", "msg", "PENDING", "REF-4", now
        )).isInstanceOf(DataIntegrityViolationException.class);
    }
}