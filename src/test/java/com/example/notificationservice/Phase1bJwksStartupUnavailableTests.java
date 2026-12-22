package com.example.notificationservice;

import com.example.notificationservice.support.TestJwksSupport;
import com.nimbusds.jose.jwk.RSAKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "security-test"})
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class Phase1bJwksStartupUnavailableTests {

    private static final int CLOSED_JWKS_PORT = allocateClosedPort();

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
        registry.add("jwt.jwks-uri", () -> "http://127.0.0.1:" + CLOSED_JWKS_PORT + "/.well-known/jwks.json");
        registry.add("jwt.jwks.connect-timeout-ms", () -> "300");
        registry.add("jwt.jwks.read-timeout-ms", () -> "300");
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void contextStartsWhenJwksEndpointIsDownAndFirstBearerRequestReturns503ViaJwksUnavailableFilterWithoutLeakingUri(
            CapturedOutput output
    ) throws Exception {
        RSAKey key = TestJwksSupport.generateRsaKey();
        String token = TestJwksSupport.createToken(
                key,
                TestJwksSupport.DEFAULT_ISSUER,
                1L,
                "alice@novabank.local",
                List.of("CUSTOMER"),
                Instant.now().plusSeconds(900)
        );

        // Because SecurityConfig's AuthenticationEntryPoint writes 401 only, receiving 503 + the filter WARN log
        // proves empirically that jwksUnavailableFilter (not entryPoint) handles AuthenticationServiceException.
        MvcResult result = mockMvc.perform(get("/test-security/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.statusCode").value(503))
                .andExpect(jsonPath("$.message").value("Authentication service temporarily unavailable"))
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertThat(body).doesNotContain("127.0.0.1").doesNotContain(String.valueOf(CLOSED_JWKS_PORT));

        String logs = output.getOut();
        assertThat(logs)
                .contains("JWT verification failed because JWKS endpoint is unavailable")
                .contains("AuthenticationServiceException")
                .doesNotContain(token)
                .doesNotContain("alice@novabank.local");
    }

    @Test
    void unauthenticatedRequestReturns401ViaEntryPointEvenWhenJwksEndpointIsDown() throws Exception {
        mockMvc.perform(get("/test-security/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.statusCode").value(401))
                .andExpect(jsonPath("$.message").value("Unauthorized"));
    }

    private static int allocateClosedPort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}