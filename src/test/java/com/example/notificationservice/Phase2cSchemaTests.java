package com.example.notificationservice;

import com.example.notificationservice.support.PostgresTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.sql.DataSource;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@ActiveProfiles("test")
class Phase2cSchemaTests {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        PostgresTestSupport.register(registry);
    }

    @Autowired
    private DataSource dataSource;

    @Test
    void processedEventsHasCompositePrimaryKeyAndProcessedAtIndex() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        Integer idx = jdbc.queryForObject(
                "SELECT count(*) FROM pg_indexes WHERE tablename = 'processed_events' "
                        + "AND indexname IN ('pk_processed_events', 'idx_processed_events_processed_at')",
                Integer.class);
        assertEquals(2, idx.intValue());

        String id = "pk-test-evt-" + UUID.randomUUID();
        jdbc.update("INSERT INTO processed_events (event_id, handler_name) VALUES (?, ?)", id, "h1");
        jdbc.update("INSERT INTO processed_events (event_id, handler_name) VALUES (?, ?)", id, "h2");
        assertThrows(DataAccessException.class,
                () -> jdbc.update("INSERT INTO processed_events (event_id, handler_name) VALUES (?, ?)", id, "h1"));
        jdbc.update("DELETE FROM processed_events WHERE event_id = ?", id);
    }

    @Test
    void processedEventsChangesetIsAppliedInProdContext() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        Integer n = jdbc.queryForObject(
                "SELECT count(*) FROM databasechangelog WHERE id = '2025-01-002-create-processed-events-table' AND author = 'nova'",
                Integer.class);
        assertEquals(1, n.intValue());
    }
}
