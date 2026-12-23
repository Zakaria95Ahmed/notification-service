package com.example.notificationservice;

import com.example.notificationservice.idempotency.ProcessedEventStore;
import com.example.notificationservice.support.PostgresTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
@ActiveProfiles("test")
class Phase2cIdempotencyIntegrationTests {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        PostgresTestSupport.register(registry);
    }

    @Autowired
    private ProcessedEventStore store;
    @Autowired
    private PlatformTransactionManager txManager;
    @Autowired
    private DataSource dataSource;

    private TransactionTemplate tx() {
        return new TransactionTemplate(txManager);
    }

    @Test
    void sameEventAndHandlerIsMarkedOnlyOnce() {
        String id = "evt-" + UUID.randomUUID();
        Boolean first = tx().execute(s -> store.markProcessed(id, "h1"));
        Boolean second = tx().execute(s -> store.markProcessed(id, "h1"));
        assertEquals(Boolean.TRUE, first);
        assertEquals(Boolean.FALSE, second);
    }

    @Test
    void sameEventWithDifferentHandlerIsIndependent() {
        String id = "evt-" + UUID.randomUUID();
        Boolean a = tx().execute(s -> store.markProcessed(id, "h1"));
        Boolean b = tx().execute(s -> store.markProcessed(id, "h2"));
        assertEquals(Boolean.TRUE, a);
        assertEquals(Boolean.TRUE, b);
    }

    @Test
    void retentionDeletesOnlyOldMarkers() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        String oldId = "evt-old-" + UUID.randomUUID();
        String freshId = "evt-fresh-" + UUID.randomUUID();
        jdbc.update("INSERT INTO processed_events (event_id, handler_name, processed_at) VALUES (?, 'h-old', now() - interval '40 days')", oldId);
        tx().execute(s -> store.markProcessed(freshId, "h-fresh"));

        tx().execute(s -> store.deleteOlderThanDays(30));

        Integer oldCount = jdbc.queryForObject("SELECT count(*) FROM processed_events WHERE event_id = ?", Integer.class, oldId);
        Integer freshCount = jdbc.queryForObject("SELECT count(*) FROM processed_events WHERE event_id = ?", Integer.class, freshId);
        assertEquals(0, oldCount.intValue());
        assertEquals(1, freshCount.intValue());
    }
}
