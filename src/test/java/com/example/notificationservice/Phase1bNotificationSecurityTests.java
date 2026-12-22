package com.example.notificationservice;

import com.example.notificationservice.support.TestJwksSupport;
import com.example.notificationservice.support.TestSecurityProbeController;
import com.nimbusds.jose.jwk.RSAKey;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "security-test"})
@Testcontainers
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class Phase1bNotificationSecurityTests {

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

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TestSecurityProbeController testSecurityProbeController;

    @Test
    @Order(1)
    void fetchesJwksLazilyFromLocalHttpServerCachesByKidAndRefetchesOnUnknownKid() throws Exception {
        // Lazy fetch: zero HTTP requests during startup
        assertThat(jwks.getRequestCount()).isZero();

        String firstKid = jwks.getActiveKey().getKeyID();
        String token1 = jwks.createToken("alice@novabank.local", List.of("CUSTOMER"));

        mockMvc.perform(get("/test-security/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.subject").value("alice@novabank.local"));

        assertThat(jwks.getRequestCount()).isEqualTo(1);

        // Cached hit for same kid
        mockMvc.perform(get("/test-security/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token1))
                .andExpect(status().isOk());

        assertThat(jwks.getRequestCount()).isEqualTo(1);

        // Rotate key on local JWKS server -> unknown kid triggers refetch
        RSAKey rotated = jwks.rotateKeyPair();
        assertThat(rotated.getKeyID()).isNotEqualTo(firstKid);
        String token2 = jwks.createToken("alice@novabank.local", List.of("CUSTOMER"));

        mockMvc.perform(get("/test-security/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.subject").value("alice@novabank.local"));

        assertThat(jwks.getRequestCount()).isGreaterThanOrEqualTo(2);
    }

    @Test
    @Order(2)
    void validRs256TokenAuthenticatesAndExtractsPrincipalAndRolesWithoutPrefix() throws Exception {
        String token = jwks.createToken("alice@novabank.local", List.of("CUSTOMER", "ADMIN"));

        mockMvc.perform(get("/test-security/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.statusCode").value(200))
                .andExpect(jsonPath("$.data.subject").value("alice@novabank.local"))
                .andExpect(jsonPath("$.data.authorities[0]").value("ADMIN"))
                .andExpect(jsonPath("$.data.authorities[1]").value("CUSTOMER"));
    }

    @Test
    @Order(3)
    void missingTokenOnProtectedEndpointReturns401ApiResponseWithBareBearerHeader() throws Exception {
        mockMvc.perform(get("/test-security/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.statusCode").value(401))
                .andExpect(jsonPath("$.message").value("Unauthorized"));
    }

    @Test
    @Order(4)
    void rejectsExpiredWrongSignatureWrongIssuerAlgNoneAndLegacyHs512With401ApiResponse() throws Exception {
        String expired = jwks.createToken("alice@novabank.local", List.of("CUSTOMER"), Instant.now().minusSeconds(120));
        String wrongSig = jwks.createTokenSignedWith(TestJwksSupport.generateRsaKey(), "alice@novabank.local", List.of("CUSTOMER"));
        String wrongIssuer = jwks.createTokenWithIssuer("alice@novabank.local", List.of("CUSTOMER"), "evil-issuer");
        String algNone = TestJwksSupport.createAlgNoneToken("alice@novabank.local", List.of("ADMIN"));
        String legacyHs512 = TestJwksSupport.createLegacyHs512Token("alice@novabank.local", List.of("ADMIN"));
        String malformed = "not.a.valid.jwt";

        for (String badToken : List.of(expired, wrongSig, wrongIssuer, algNone, legacyHs512, malformed)) {
            mockMvc.perform(get("/test-security/me")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + badToken))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.statusCode").value(401))
                    .andExpect(jsonPath("$.message").value("Unauthorized"));
        }
    }

    @Test
    @Order(5)
    void roleInjectionViaHeadersQueryParamsAndBodyDoesNotElevateCustomerToAdmin() throws Exception {
        String customerToken = jwks.createToken("alice@novabank.local", List.of("CUSTOMER"));

        mockMvc.perform(get("/test-security/admin")
                        .param("role", "ADMIN")
                        .param("roles", "ADMIN")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .header("X-Role", "ADMIN")
                        .header("X-Roles", "ADMIN")
                        .header("X-User-Roles", "ADMIN"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.statusCode").value(403))
                .andExpect(jsonPath("$.message").value("Access denied"));

        mockMvc.perform(post("/test-security/admin")
                        .param("role", "ADMIN")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .header("X-Role", "ADMIN")
                        .header("X-Roles", "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"ADMIN\",\"roles\":[\"ADMIN\"]}"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.statusCode").value(403))
                .andExpect(jsonPath("$.message").value("Access denied"));
    }

    @Test
    @Order(6)
    void adminEndpointAllowsAdminWith200AndRejectsCustomerAndMissingRolesWith403ApiResponse() throws Exception {
        String adminToken = jwks.createToken("admin@novabank.local", List.of("ADMIN"));
        String customerToken = jwks.createToken("alice@novabank.local", List.of("CUSTOMER"));
        String noRolesToken = jwks.createTokenWithoutRolesClaim("alice@novabank.local");

        mockMvc.perform(get("/test-security/admin")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusCode").value(200))
                .andExpect(jsonPath("$.data").value("allowed"));

        mockMvc.perform(get("/test-security/admin")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.statusCode").value(403))
                .andExpect(jsonPath("$.message").value("Access denied"));

        mockMvc.perform(get("/test-security/admin")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + noRolesToken))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.statusCode").value(403))
                .andExpect(jsonPath("$.message").value("Access denied"));
    }

    @Test
    @Order(7)
    @WithMockUser(username = "alice@novabank.local", authorities = {"CUSTOMER"})
    void directBeanInvocationAsCustomerRejectedByMethodSecurity() {
        assertThatThrownBy(() -> testSecurityProbeController.adminGet())
                .isInstanceOf(AuthorizationDeniedException.class);
        assertThatThrownBy(() -> testSecurityProbeController.adminPost("{}"))
                .isInstanceOf(AuthorizationDeniedException.class);
    }

    @Test
    @Order(99)
    void unknownUnregisteredKidReturns401ApiResponse() throws Exception {
        RSAKey unknownKey = TestJwksSupport.generateRsaKey();
        String unknownKidToken = jwks.createTokenSignedWith(unknownKey, "alice@novabank.local", List.of("CUSTOMER"));

        mockMvc.perform(get("/test-security/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + unknownKidToken))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.statusCode").value(401))
                .andExpect(jsonPath("$.message").value("Unauthorized"));
    }
}