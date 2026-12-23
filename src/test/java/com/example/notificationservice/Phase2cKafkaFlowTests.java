package com.example.notificationservice;

import com.example.notificationservice.enums.NotificationStatus;
import com.example.notificationservice.repository.NotificationRepository;
import com.example.notificationservice.support.PostgresTestSupport;
import com.example.notificationservice.support.TestEvents;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = "spring.kafka.listener.auto-startup=true")
@ActiveProfiles("test")
@EmbeddedKafka(partitions = 1,
        topics = {"user.registered", "account.balance.changed", "user.registered.DLT", "account.balance.changed.DLT"},
        bootstrapServersProperty = "spring.kafka.bootstrap-servers")
class Phase2cKafkaFlowTests {

    private static final long WAIT_MS = 40_000;

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        PostgresTestSupport.register(registry);
    }

    @MockitoBean
    private JavaMailSender mailSender;

    @Autowired
    private NotificationRepository notificationRepository;
    @Autowired
    private DataSource dataSource;
    @Value("${spring.kafka.bootstrap-servers}")
    private String bootstrap;

    private DefaultKafkaProducerFactory<String, String> producerFactory;
    private KafkaTemplate<String, String> producer;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        when(mailSender.createMimeMessage()).thenAnswer(i -> new MimeMessage(Session.getInstance(new Properties())));
        Map<String, Object> cfg = new HashMap<>();
        cfg.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap);
        cfg.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        cfg.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        producerFactory = new DefaultKafkaProducerFactory<>(cfg);
        producer = new KafkaTemplate<>(producerFactory);
        jdbc = new JdbcTemplate(dataSource);
    }

    @AfterEach
    void tearDown() {
        producerFactory.destroy();
    }

    private void send(String topic, String key, String json, String typeId) throws Exception {
        ProducerRecord<String, String> rec = new ProducerRecord<>(topic, key, json);
        rec.headers().add("__TypeId__", typeId.getBytes(StandardCharsets.UTF_8));
        producer.send(rec).get(15, TimeUnit.SECONDS);
    }

    private static boolean waitUntil(BooleanSupplier cond, long timeoutMs) throws InterruptedException {
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end) {
            if (cond.getAsBoolean()) {
                return true;
            }
            Thread.sleep(200);
        }
        return cond.getAsBoolean();
    }

    private long sentCountForEmail(String email) {
        return notificationRepository.findAll().stream()
                .filter(n -> email.equals(n.getRecipientEmail()) && n.getStatus() == NotificationStatus.SENT).count();
    }

    private List<ConsumerRecord<String, String>> awaitDlt(String topic, String key) {
        Map<String, Object> cfg = new HashMap<>();
        cfg.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap);
        cfg.put(ConsumerConfig.GROUP_ID_CONFIG, "dlt-check-" + UUID.randomUUID());
        cfg.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        cfg.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        cfg.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        cfg.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        List<ConsumerRecord<String, String>> found = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(cfg)) {
            consumer.subscribe(List.of(topic));
            long end = System.currentTimeMillis() + WAIT_MS;
            while (System.currentTimeMillis() < end && found.isEmpty()) {
                for (ConsumerRecord<String, String> r : consumer.poll(Duration.ofMillis(500))) {
                    if (key.equals(r.key())) {
                        found.add(r);
                    }
                }
            }
        }
        return found;
    }

    private int markerCount(String eventId) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM processed_events WHERE event_id = ?", Integer.class, eventId);
        return n == null ? 0 : n;
    }

    @Test
    void userRegisteredV2WireFormatReachesEmailAndSavesNotification() throws Exception {
        String email = "reg-" + UUID.randomUUID() + "@example.test";
        String eventId = "evt-" + UUID.randomUUID();

        send("user.registered", email, TestEvents.userRegisteredJson(eventId, email), "userRegisteredV2");

        assertTrue(waitUntil(() -> sentCountForEmail(email) == 1, WAIT_MS));
        var row = notificationRepository.findAll().stream().filter(n -> email.equals(n.getRecipientEmail())).findFirst().orElseThrow();
        assertTrue(row.getSubject().startsWith("Welcome to "));
        assertEquals(1, markerCount(eventId));
    }

    @Test
    void balanceChangedWireFormatReachesEmailAndSavesNotification() throws Exception {
        String email = "bal-" + UUID.randomUUID() + "@example.test";
        String ref = "DEP-" + UUID.randomUUID();
        String eventId = "evt-" + UUID.randomUUID();

        send("account.balance.changed", "0010000001",
                TestEvents.balanceChangedJson(eventId, email, "CREDIT", "25.5000", ref), "balanceChanged");

        assertTrue(waitUntil(() -> sentCountForEmail(email) == 1, WAIT_MS));
        var row = notificationRepository.findAll().stream().filter(n -> ref.equals(n.getTransactionReference())).findFirst().orElseThrow();
        assertEquals("Credit Alert: [" + ref + "]", row.getSubject());
        assertEquals(1, markerCount(eventId));
    }

    @Test
    void sameEventDeliveredTwiceSendsOnlyOneEmail() throws Exception {
        String emailA = "dup-" + UUID.randomUUID() + "@example.test";
        String emailB = "dup-" + UUID.randomUUID() + "@example.test";
        String json = TestEvents.userRegisteredJson("evt-" + UUID.randomUUID(), emailA);

        send("user.registered", emailA, json, "userRegisteredV2");
        send("user.registered", emailA, json, "userRegisteredV2");
        send("user.registered", emailB, TestEvents.userRegisteredJson("evt-" + UUID.randomUUID(), emailB), "userRegisteredV2");

        assertTrue(waitUntil(() -> sentCountForEmail(emailB) == 1, WAIT_MS));
        assertEquals(1, sentCountForEmail(emailA));
    }

    @Test
    void failingHandlerIsRetriedThenPublishedToDltWithoutMarkerAndNextMessageStillProcessed() throws Exception {
        String failing = "fail-" + UUID.randomUUID() + "@example.test";
        String good = "good-" + UUID.randomUUID() + "@example.test";
        String failingEventId = "evt-" + UUID.randomUUID();
        String goodEventId = "evt-" + UUID.randomUUID();
        doAnswer(inv -> {
            MimeMessage m = inv.getArgument(0);
            if (failing.equals(m.getAllRecipients()[0].toString())) {
                throw new MailSendException("smtp down");
            }
            return null;
        }).when(mailSender).send(any(MimeMessage.class));

        send("user.registered", failing, TestEvents.userRegisteredJson(failingEventId, failing), "userRegisteredV2");
        send("user.registered", good, TestEvents.userRegisteredJson(goodEventId, good), "userRegisteredV2");

        assertTrue(waitUntil(() -> sentCountForEmail(good) == 1, WAIT_MS));
        List<ConsumerRecord<String, String>> dlt = awaitDlt("user.registered.DLT", failing);
        assertFalse(dlt.isEmpty());
        assertTrue(dlt.get(0).value().contains(failingEventId));
        assertEquals(0, markerCount(failingEventId));
        assertEquals(1, markerCount(goodEventId));
        long failedRows = notificationRepository.findAll().stream()
                .filter(n -> failing.equals(n.getRecipientEmail()) && n.getStatus() == NotificationStatus.FAILED).count();
        assertTrue(failedRows >= 1);
        assertEquals(0, sentCountForEmail(failing));
    }

    @Test
    void malformedJsonGoesToDltWithoutBlockingNextValidMessage() throws Exception {
        String badKey = "bad-" + UUID.randomUUID() + "@example.test";
        String good = "ok-" + UUID.randomUUID() + "@example.test";
        String raw = "{not-json-" + UUID.randomUUID();

        send("user.registered", badKey, raw, "userRegisteredV2");
        send("user.registered", good, TestEvents.userRegisteredJson("evt-" + UUID.randomUUID(), good), "userRegisteredV2");

        assertTrue(waitUntil(() -> sentCountForEmail(good) == 1, WAIT_MS));
        List<ConsumerRecord<String, String>> dlt = awaitDlt("user.registered.DLT", badKey);
        assertFalse(dlt.isEmpty());
        assertEquals(raw, dlt.get(0).value());
    }

    @Test
    void unknownTypeIdHeaderGoesToDltWithoutReachingEmailService() throws Exception {
        String email = "unk-" + UUID.randomUUID() + "@example.test";
        String eventId = "evt-" + UUID.randomUUID();

        send("user.registered", email, TestEvents.userRegisteredJson(eventId, email), "someUnknownType");

        List<ConsumerRecord<String, String>> dlt = awaitDlt("user.registered.DLT", email);
        assertFalse(dlt.isEmpty());
        assertTrue(notificationRepository.findAll().stream().noneMatch(n -> email.equals(n.getRecipientEmail())));
        assertEquals(0, markerCount(eventId));
    }
}
