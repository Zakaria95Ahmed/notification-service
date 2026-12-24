package com.example.notificationservice;

import com.example.notificationservice.support.TestJwksSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Testcontainers
class ManagementActuatorIntegrationTests {

    private static TestJwksSupport jwks;

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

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
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.liquibase.user", postgres::getUsername);
        registry.add("spring.liquibase.password", postgres::getPassword);
        registry.add("spring.liquibase.contexts", () -> "test");
        registry.add("jwt.jwks-uri", () -> jwks.getJwksUri());
    }

    @LocalServerPort
    private int serverPort;

    @LocalManagementPort
    private int managementPort;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Test
    void managementPortExposesHealthInfoProbesAndReturns200EvenWithUnreachableMail() throws Exception {
        assertThat(managementPort).isNotEqualTo(serverPort);

        HttpResponse<String> health = get(managementPort, "/actuator/health", null);
        HttpResponse<String> info = get(managementPort, "/actuator/info", null);
        HttpResponse<String> liveness = get(managementPort, "/actuator/health/liveness", null);
        HttpResponse<String> readiness = get(managementPort, "/actuator/health/readiness", null);

        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(health.body()).contains("\"status\":\"UP\"");
        assertThat(info.statusCode()).isEqualTo(200);
        assertThat(liveness.statusCode()).isEqualTo(200);
        assertThat(readiness.statusCode()).isEqualTo(200);
    }

    @Test
    void unexposedEnvEndpointOnManagementPortReturns404WithTokenAnd401WithoutToken() throws Exception {
        String adminToken = jwks.createToken("admin@novabank.local", List.of("ADMIN"));

        HttpResponse<String> withAdmin = get(managementPort, "/actuator/env", "Bearer " + adminToken);
        HttpResponse<String> withoutToken = get(managementPort, "/actuator/env", null);

        assertThat(withAdmin.statusCode()).isEqualTo(404);
        assertThat(withoutToken.statusCode()).isEqualTo(401);
        assertThat(withoutToken.headers().firstValue("WWW-Authenticate")).contains("Bearer");
        assertThat(withoutToken.headers().firstValue("Content-Type").orElse("")).contains("application/json");
        assertThat(withoutToken.body()).contains("\"statusCode\":401").contains("\"message\":\"Unauthorized\"");

        // Application port (8083) is also protected by Spring Security (no longer open)
        HttpResponse<String> appPortUnauth = get(serverPort, "/any-unauthenticated-path", null);
        assertThat(appPortUnauth.statusCode()).isEqualTo(401);
        assertThat(appPortUnauth.headers().firstValue("WWW-Authenticate")).contains("Bearer");
        assertThat(appPortUnauth.body()).contains("\"statusCode\":401");
    }

    private HttpResponse<String> get(int port, String path, String authHeader) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(5))
                .GET();
        if (authHeader != null) {
            builder.header("Authorization", authHeader);
        }
        return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @org.junit.jupiter.api.Test
    void prometheusEndpointOnManagementPortExposesMetricsWithoutAuth(
            @org.springframework.beans.factory.annotation.Autowired org.springframework.core.env.Environment environment)
            throws Exception {
        Integer managementPort = environment.getProperty("local.management.port", Integer.class);
        org.junit.jupiter.api.Assertions.assertNotNull(managementPort, "management port was not resolved");
        java.net.http.HttpClient client = java.net.http.HttpClient.newBuilder()
                .version(java.net.http.HttpClient.Version.HTTP_1_1)
                .build();
        java.net.http.HttpRequest request = java.net.http.HttpRequest
                .newBuilder(java.net.URI.create("http://127.0.0.1:" + managementPort + "/actuator/prometheus"))
                .GET()
                .build();
        java.net.http.HttpResponse<String> response =
                client.send(request, java.net.http.HttpResponse.BodyHandlers.ofString());
        org.junit.jupiter.api.Assertions.assertEquals(200, response.statusCode());
        org.junit.jupiter.api.Assertions.assertTrue(response.body().contains("jvm_memory_used_bytes"),
                "jvm metrics are missing from the prometheus output");
        org.junit.jupiter.api.Assertions.assertTrue(response.body().contains("application=\""),
                "the application tag is missing from the prometheus output");
    }
}