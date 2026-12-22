package com.pitchside.backend.service;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import com.pitchside.backend.entity.Role;
import com.pitchside.backend.entity.User;
import com.pitchside.backend.security.AuthenticatedUser;

import static org.assertj.core.api.Assertions.assertThat;

class JwtServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void generatesAndParsesValidTokenWithRole() {
        JwtService jwtService = new JwtService("test-secret-key-at-least-32-bytes-long", 3600, objectMapper);
        User admin = User.builder()
                .id(42L)
                .email("admin@krikbuzz.live")
                .name("Admin")
                .role(Role.ADMIN)
                .build();

        String token = jwtService.generateToken(admin);
        AuthenticatedUser parsed = jwtService.parseToken(token).orElseThrow();

        assertThat(parsed.userId()).isEqualTo(42L);
        assertThat(parsed.email()).isEqualTo("admin@krikbuzz.live");
        assertThat(parsed.name()).isEqualTo("Admin");
        assertThat(parsed.role()).isEqualTo(Role.ADMIN);
    }

    @Test
    void rejectsTamperedAndExpiredTokens() {
        JwtService jwtService = new JwtService("test-secret-key-at-least-32-bytes-long", 3600, objectMapper);
        JwtService expiredJwt = new JwtService("test-secret-key-at-least-32-bytes-long", -10, objectMapper);
        User fan = User.builder().id(1L).email("fan@example.com").name("Fan").role(Role.FAN).build();

        String valid = jwtService.generateToken(fan);
        assertThat(jwtService.parseToken(valid + "x")).isEmpty();

        String expired = expiredJwt.generateToken(fan);
        assertThat(jwtService.parseToken(expired)).isEmpty();
    }
}
