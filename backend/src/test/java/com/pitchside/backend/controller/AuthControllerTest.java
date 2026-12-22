package com.pitchside.backend.controller;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

import com.pitchside.backend.entity.Role;
import com.pitchside.backend.entity.User;
import com.pitchside.backend.repository.UserRepository;
import com.pitchside.backend.service.JwtService;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AuthControllerTest {

    @Mock
    private UserRepository userRepository;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private JwtService jwtService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        jwtService = new JwtService("test-secret-key-at-least-32-bytes-long", 3600, new ObjectMapper());
        AuthController controller = new AuthController(userRepository, passwordEncoder, jwtService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void signupCreatesFanUserAndRejectsDuplicateEmailWith409() throws Exception {
        when(userRepository.existsByEmailIgnoreCase("fan@krikbuzz.live")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(7L);
            return u;
        });

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "fan@krikbuzz.live", "password": "password123", "name": "Priya"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.user.id").value(7))
                .andExpect(jsonPath("$.user.role").value("FAN"));

        when(userRepository.existsByEmailIgnoreCase("fan@krikbuzz.live")).thenReturn(true);
        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "fan@krikbuzz.live", "password": "password123", "name": "Priya"}
                                """))
                .andExpect(status().isConflict());
    }

    @Test
    void loginReturnsTokenForValidPasswordAnd401ForInvalid() throws Exception {
        User admin = User.builder()
                .id(1L)
                .email("admin@krikbuzz.live")
                .passwordHash(passwordEncoder.encode("secret123"))
                .name("Admin")
                .role(Role.ADMIN)
                .build();
        when(userRepository.findByEmailIgnoreCase("admin@krikbuzz.live")).thenReturn(Optional.of(admin));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "admin@krikbuzz.live", "password": "secret123"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.user.role").value("ADMIN"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "admin@krikbuzz.live", "password": "wrong"}
                                """))
                .andExpect(status().isUnauthorized());
    }
}
