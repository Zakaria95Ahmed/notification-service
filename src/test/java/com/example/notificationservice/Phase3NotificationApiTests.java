package com.example.notificationservice;

import com.example.notificationservice.entity.Notification;
import com.example.notificationservice.enums.NotificationStatus;
import com.example.notificationservice.enums.NotificationType;
import com.example.notificationservice.repository.NotificationRepository;
import com.example.notificationservice.support.PostgresTestSupport;
import com.example.notificationservice.support.TestJwksSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase3NotificationApiTests {

    private static TestJwksSupport jwks;

    @BeforeAll
    static void startJwks() {
        jwks = TestJwksSupport.start();
    }

    @AfterAll
    static void stopJwks() {
        if (jwks != null) {
            jwks.close();
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        PostgresTestSupport.register(registry);
        registry.add("jwt.jwks-uri", () -> jwks.getJwksUri());
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private NotificationRepository repository;

    private static String email(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@novabank.test";
    }

    private static String bearer(String email) {
        return "Bearer " + jwks.createToken(email, List.of("CUSTOMER"));
    }

    private Notification save(String email, NotificationStatus status, String subject, String reference, String createdAt) {
        return repository.save(Notification.builder()
                .recipientEmail(email)
                .type(NotificationType.EMAIL)
                .subject(subject)
                .message("<html><body>full email body</body></html>")
                .status(status)
                .transactionReference(reference)
                .createdAt(Instant.parse(createdAt))
                .build());
    }

    @Test
    void listReturnsOnlyTheCallersSentNotificationsNewestFirstWithoutMessageBodyAndWithTotalCountHeader() throws Exception {
        String alice = email("alice");
        String bob = email("bob");
        save(alice, NotificationStatus.SENT, "oldest", "R1", "2026-01-01T10:00:00Z");
        save(alice, NotificationStatus.SENT, "middle", "R2", "2026-01-02T10:00:00Z");
        save(alice, NotificationStatus.SENT, "newest", "R3", "2026-01-03T10:00:00Z");
        save(alice, NotificationStatus.FAILED, "failed-one", null, "2026-01-04T10:00:00Z");
        save(bob, NotificationStatus.SENT, "bobs", "R4", "2026-01-05T10:00:00Z");

        mockMvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, bearer(alice)))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "3"))
                .andExpect(jsonPath("$.statusCode").value(200))
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].subject").value("newest"))
                .andExpect(jsonPath("$.data[1].subject").value("middle"))
                .andExpect(jsonPath("$.data[2].subject").value("oldest"))
                .andExpect(jsonPath("$.data[0].transactionReference").value("R3"))
                .andExpect(jsonPath("$.data[0].type").value("EMAIL"))
                .andExpect(jsonPath("$.data[0].read").value(false))
                .andExpect(jsonPath("$.data[0].createdAt").value("2026-01-03T10:00:00Z"))
                .andExpect(jsonPath("$.data[0].message").doesNotExist())
                .andExpect(jsonPath("$.data[0].recipientEmail").doesNotExist());
    }

    @Test
    void listIsEmptyWithZeroTotalForAUserWithoutNotifications() throws Exception {
        mockMvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, bearer(email("nobody"))))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "0"))
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void pagingHonoursPageAndSizeAndInvalidValuesReturn400ApiResponse() throws Exception {
        String alice = email("alice");
        save(alice, NotificationStatus.SENT, "n1", "R1", "2026-01-01T10:00:00Z");
        save(alice, NotificationStatus.SENT, "n2", "R2", "2026-01-02T10:00:00Z");
        save(alice, NotificationStatus.SENT, "n3", "R3", "2026-01-03T10:00:00Z");
        String auth = bearer(alice);

        mockMvc.perform(get("/api/notifications?page=0&size=2").header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "3"))
                .andExpect(jsonPath("$.data.length()").value(2));
        mockMvc.perform(get("/api/notifications?page=1&size=2").header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "3"))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].subject").value("n1"));

        for (String bad : List.of("page=-1", "size=0", "size=101", "page=abc", "size=xyz")) {
            mockMvc.perform(get("/api/notifications?" + bad).header(HttpHeaders.AUTHORIZATION, auth))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.statusCode").value(400));
        }
    }

    @Test
    void unreadCountCountsOnlyTheCallersSentUnreadNotificationsAndDropsAfterMarkRead() throws Exception {
        String alice = email("alice");
        String bob = email("bob");
        Notification first = save(alice, NotificationStatus.SENT, "a1", "R1", "2026-01-01T10:00:00Z");
        save(alice, NotificationStatus.SENT, "a2", "R2", "2026-01-02T10:00:00Z");
        save(alice, NotificationStatus.FAILED, "a3", null, "2026-01-03T10:00:00Z");
        save(bob, NotificationStatus.SENT, "b1", "R3", "2026-01-04T10:00:00Z");
        String auth = bearer(alice);

        mockMvc.perform(get("/api/notifications/unread-count").header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(2));

        mockMvc.perform(patch("/api/notifications/{id}/read", first.getId()).header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/notifications/unread-count").header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(1));
    }

    @Test
    void markReadSetsReadAtOnceAndIsIdempotent() throws Exception {
        String alice = email("alice");
        Notification n = save(alice, NotificationStatus.SENT, "a1", "R1", "2026-01-01T10:00:00Z");
        String auth = bearer(alice);

        mockMvc.perform(patch("/api/notifications/{id}/read", n.getId()).header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(n.getId().intValue()))
                .andExpect(jsonPath("$.data.read").value(true));
        Instant first = repository.findById(n.getId()).orElseThrow().getReadAt();
        assertThat(first).isNotNull();

        mockMvc.perform(patch("/api/notifications/{id}/read", n.getId()).header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.read").value(true));
        Instant second = repository.findById(n.getId()).orElseThrow().getReadAt();
        assertThat(second).isEqualTo(first);
    }

    @Test
    void markReadReturns404ForAnotherUsersFailedOrMissingNotificationAnd400ForNonNumericId() throws Exception {
        String alice = email("alice");
        String bob = email("bob");
        Notification alices = save(alice, NotificationStatus.SENT, "a1", "R1", "2026-01-01T10:00:00Z");
        Notification failed = save(alice, NotificationStatus.FAILED, "a2", null, "2026-01-02T10:00:00Z");

        mockMvc.perform(patch("/api/notifications/{id}/read", alices.getId()).header(HttpHeaders.AUTHORIZATION, bearer(bob)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.statusCode").value(404))
                .andExpect(jsonPath("$.message").value("Notification not found"));
        assertThat(repository.findById(alices.getId()).orElseThrow().getReadAt()).isNull();

        mockMvc.perform(patch("/api/notifications/{id}/read", failed.getId()).header(HttpHeaders.AUTHORIZATION, bearer(alice)))
                .andExpect(status().isNotFound());
        assertThat(repository.findById(failed.getId()).orElseThrow().getReadAt()).isNull();

        mockMvc.perform(patch("/api/notifications/{id}/read", 999999999L).header(HttpHeaders.AUTHORIZATION, bearer(alice)))
                .andExpect(status().isNotFound());

        mockMvc.perform(patch("/api/notifications/abc/read").header(HttpHeaders.AUTHORIZATION, bearer(alice)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid request parameter"));
    }

    @Test
    void readAllMarksOnlyTheCallersUnreadSentNotificationsAndReturnsTheCount() throws Exception {
        String alice = email("alice");
        String bob = email("bob");
        save(alice, NotificationStatus.SENT, "a1", "R1", "2026-01-01T10:00:00Z");
        save(alice, NotificationStatus.SENT, "a2", "R2", "2026-01-02T10:00:00Z");
        save(alice, NotificationStatus.SENT, "a3", "R3", "2026-01-03T10:00:00Z");
        Notification failed = save(alice, NotificationStatus.FAILED, "a4", null, "2026-01-04T10:00:00Z");
        save(bob, NotificationStatus.SENT, "b1", "R4", "2026-01-05T10:00:00Z");
        String authAlice = bearer(alice);

        mockMvc.perform(post("/api/notifications/read-all").header(HttpHeaders.AUTHORIZATION, authAlice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.updated").value(3));
        mockMvc.perform(post("/api/notifications/read-all").header(HttpHeaders.AUTHORIZATION, authAlice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.updated").value(0));

        mockMvc.perform(get("/api/notifications/unread-count").header(HttpHeaders.AUTHORIZATION, authAlice))
                .andExpect(jsonPath("$.data.count").value(0));
        mockMvc.perform(get("/api/notifications/unread-count").header(HttpHeaders.AUTHORIZATION, bearer(bob)))
                .andExpect(jsonPath("$.data.count").value(1));
        assertThat(repository.findById(failed.getId()).orElseThrow().getReadAt()).isNull();
    }

    @Test
    void requestsWithoutTokenReturn401ApiResponse() throws Exception {
        mockMvc.perform(get("/api/notifications"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.statusCode").value(401));
        mockMvc.perform(get("/api/notifications/unread-count"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(patch("/api/notifications/1/read"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/notifications/read-all"))
                .andExpect(status().isUnauthorized());
    }
}