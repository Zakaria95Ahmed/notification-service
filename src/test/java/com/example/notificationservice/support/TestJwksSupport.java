package com.example.notificationservice.support;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public final class TestJwksSupport implements AutoCloseable {

    public static final String DEFAULT_ISSUER = "novabank-user-account-service";

    private final HttpServer server;
    private final ExecutorService executor;
    private final AtomicReference<RSAKey> activeKey = new AtomicReference<>();
    private final AtomicInteger requestCount = new AtomicInteger(0);

    private TestJwksSupport() throws Exception {
        this.activeKey.set(generateRsaKey());
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.executor = Executors.newCachedThreadPool();
        this.server.setExecutor(this.executor);

        this.server.createContext("/.well-known/jwks.json", exchange -> {
            requestCount.incrementAndGet();
            RSAKey current = activeKey.get();
            String jwksJson = new JWKSet(current.toPublicJWK()).toString();
            byte[] bytes = jwksJson.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        this.server.start();
    }

    public static TestJwksSupport start() {
        try {
            return new TestJwksSupport();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to start local JWKS HttpServer", ex);
        }
    }

    public static RSAKey generateRsaKey() {
        try {
            RSAKey raw = new RSAKeyGenerator(2048)
                    .keyUse(KeyUse.SIGNATURE)
                    .algorithm(JWSAlgorithm.RS256)
                    .generate();
            String thumbprint = raw.computeThumbprint().toString();
            return new RSAKey.Builder(raw).keyID(thumbprint).build();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to generate RSA test key", ex);
        }
    }

    public String getJwksUri() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/.well-known/jwks.json";
    }

    public int getRequestCount() {
        return requestCount.get();
    }

    public RSAKey getActiveKey() {
        return activeKey.get();
    }

    public RSAKey rotateKeyPair() {
        RSAKey next = generateRsaKey();
        activeKey.set(next);
        return next;
    }

    public String createToken(String email, List<String> roles) {
        return createToken(activeKey.get(), DEFAULT_ISSUER, 1L, email, roles, Instant.now().plusSeconds(900));
    }

    public String createToken(String email, List<String> roles, Instant expiresAt) {
        return createToken(activeKey.get(), DEFAULT_ISSUER, 1L, email, roles, expiresAt);
    }

    public String createTokenWithIssuer(String email, List<String> roles, String issuer) {
        return createToken(activeKey.get(), issuer, 1L, email, roles, Instant.now().plusSeconds(900));
    }

    public String createTokenSignedWith(RSAKey signingKey, String email, List<String> roles) {
        return createToken(signingKey, DEFAULT_ISSUER, 1L, email, roles, Instant.now().plusSeconds(900));
    }

    public String createTokenWithoutRolesClaim(String email) {
        try {
            RSAKey key = activeKey.get();
            Instant now = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .jwtID(UUID.randomUUID().toString())
                    .issuer(DEFAULT_ISSUER)
                    .subject(email)
                    .claim("userId", 1L)
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plusSeconds(900)))
                    .build();

            JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                    .type(JOSEObjectType.JWT)
                    .keyID(key.getKeyID())
                    .build();

            SignedJWT signedJWT = new SignedJWT(header, claims);
            signedJWT.sign(new RSASSASigner(key.toRSAPrivateKey()));
            return signedJWT.serialize();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign test RS256 token without roles", ex);
        }
    }

    public static String createToken(
            RSAKey signingKey,
            String issuer,
            Long userId,
            String email,
            List<String> roles,
            Instant expiresAt
    ) {
        try {
            Instant issuedAt = expiresAt.isBefore(Instant.now())
                    ? expiresAt.minusSeconds(600)
                    : Instant.now();

            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .jwtID(UUID.randomUUID().toString())
                    .issuer(issuer)
                    .subject(email)
                    .claim("userId", userId)
                    .claim("roles", roles)
                    .issueTime(Date.from(issuedAt))
                    .expirationTime(Date.from(expiresAt))
                    .build();

            JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                    .type(JOSEObjectType.JWT)
                    .keyID(signingKey.getKeyID())
                    .build();

            SignedJWT signedJWT = new SignedJWT(header, claims);
            signedJWT.sign(new RSASSASigner(signingKey.toRSAPrivateKey()));
            return signedJWT.serialize();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign test RS256 token", ex);
        }
    }

    public static String createAlgNoneToken(String email, List<String> roles) {
        long nowSec = Instant.now().getEpochSecond();
        String rolesJson = roles.stream().map(r -> "\"" + r + "\"").reduce((a, b) -> a + "," + b).orElse("");
        String headerJson = "{\"alg\":\"none\",\"typ\":\"JWT\"}";
        String payloadJson = """
                {"sub":"%s","userId":1,"roles":[%s],"iss":"%s","jti":"%s","iat":%d,"exp":%d}
                """.formatted(email, rolesJson, DEFAULT_ISSUER, UUID.randomUUID(), nowSec, nowSec + 900);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(headerJson.getBytes(StandardCharsets.UTF_8))
                + "."
                + Base64.getUrlEncoder().withoutPadding().encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8))
                + ".";
    }

    public static String createLegacyHs512Token(String email, List<String> roles) {
        try {
            byte[] secret = "legacy-hs512-secret-key-at-least-64-bytes-long-for-rejection-test-0123456789"
                    .getBytes(StandardCharsets.UTF_8);
            Instant now = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .jwtID(UUID.randomUUID().toString())
                    .issuer(DEFAULT_ISSUER)
                    .subject(email)
                    .claim("userId", 1L)
                    .claim("roles", roles)
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plusSeconds(900)))
                    .build();
            SignedJWT signedJWT = new SignedJWT(new JWSHeader(JWSAlgorithm.HS512), claims);
            signedJWT.sign(new MACSigner(secret));
            return signedJWT.serialize();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign legacy HS512 test token", ex);
        }
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }
}