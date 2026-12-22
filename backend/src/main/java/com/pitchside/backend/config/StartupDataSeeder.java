package com.pitchside.backend.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.pitchside.backend.entity.Match;
import com.pitchside.backend.entity.Role;
import com.pitchside.backend.entity.User;
import com.pitchside.backend.repository.MatchRepository;
import com.pitchside.backend.repository.UserRepository;
import com.pitchside.backend.service.MatchResolverService;
import com.pitchside.backend.service.MatchSimulatorService;

@Component
@ConditionalOnProperty(name = "app.seed.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
@Slf4j
public class StartupDataSeeder implements ApplicationRunner {

    private final UserRepository userRepository;
    private final MatchRepository matchRepository;
    private final PasswordEncoder passwordEncoder;
    private final MatchSimulatorService matchSimulatorService;

    @Value("${ADMIN_EMAIL:admin@krikbuzz.live}")
    private String adminEmail;

    @Value("${ADMIN_PASSWORD:admin123}")
    private String adminPassword;

    @Value("${ADMIN_NAME:Krikbuzz Admin}")
    private String adminName;

    @Override
    public void run(ApplicationArguments args) {
        seedAdminUser();
        seedAndStartDemoMatch();
    }

    private void seedAdminUser() {
        String normalizedEmail = adminEmail.trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            return;
        }
        User admin = User.builder()
                .email(normalizedEmail)
                .passwordHash(passwordEncoder.encode(adminPassword))
                .name(adminName)
                .role(Role.ADMIN)
                .build();
        userRepository.save(admin);
        log.info("Seeded default ADMIN user: {}", normalizedEmail);
    }

    private void seedAndStartDemoMatch() {
        Match demo = matchRepository.findBySlug(MatchResolverService.DEMO_SLUG)
                .orElseGet(() -> matchRepository.save(Match.builder()
                        .slug(MatchResolverService.DEMO_SLUG)
                        .title("IND vs AUS - Live Demo T20")
                        .status("LIVE")
                        .teamA("IND")
                        .teamB("AUS")
                        .scoreA("0/0")
                        .oversA("0.0")
                        .runs(0)
                        .wickets(0)
                        .legalBalls(0)
                        .innings(1)
                        .runRate(0.0)
                        .currentSeq(0L)
                        .build()));
        matchSimulatorService.startSimulation(demo.getId());
        log.info("Auto-started live simulation for demo match (id={}, slug={})", demo.getId(), demo.getSlug());
    }
}
