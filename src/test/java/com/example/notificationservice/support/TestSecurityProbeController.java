package com.example.notificationservice.support;

import com.example.notificationservice.dto.ApiResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Test-only endpoints (active strictly under 'security-test' profile; never packaged in production JAR).
 */
@RestController
@Profile("security-test")
@RequestMapping("/test-security")
public class TestSecurityProbeController {

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<ProbePrincipal>> me(Authentication authentication) {
        List<String> authorities = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .sorted()
                .toList();
        return ResponseEntity.ok(new ApiResponse<>(
                200,
                "Authenticated",
                new ProbePrincipal(authentication.getName(), authorities)
        ));
    }

    @GetMapping("/admin")
    @PreAuthorize("hasAuthority('ADMIN')")
    public ResponseEntity<ApiResponse<String>> adminGet() {
        return ResponseEntity.ok(new ApiResponse<>(200, "Admin OK", "allowed"));
    }

    @PostMapping("/admin")
    @PreAuthorize("hasAuthority('ADMIN')")
    public ResponseEntity<ApiResponse<String>> adminPost(@RequestBody(required = false) String body) {
        return ResponseEntity.ok(new ApiResponse<>(200, "Admin POST OK", "allowed"));
    }

    public record ProbePrincipal(String subject, List<String> authorities) {
    }
}