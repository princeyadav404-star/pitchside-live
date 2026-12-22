package com.pitchside.backend.controller;

import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.pitchside.backend.dto.BallEventBroadcast;
import com.pitchside.backend.dto.CreateBallEventRequest;
import com.pitchside.backend.entity.BallEvent;
import com.pitchside.backend.entity.Match;
import com.pitchside.backend.repository.BallEventRepository;
import com.pitchside.backend.repository.MatchRepository;
import com.pitchside.backend.service.MatchLiveService;
import com.pitchside.backend.service.MatchResolverService;
import com.pitchside.backend.service.MatchSimulatorService;

@RestController
@RequestMapping("/api/matches")
@RequiredArgsConstructor
public class MatchController {

    private static final Set<String> VALID_STATUSES = Set.of("LIVE", "COMPLETED", "UPCOMING");

    private final MatchRepository matchRepository;
    private final BallEventRepository ballEventRepository;
    private final MatchLiveService matchLiveService;
    private final MatchSimulatorService matchSimulatorService;
    private final MatchResolverService matchResolverService;

    @GetMapping
    public List<Match> listMatches() {
        return matchRepository.findAll();
    }

    @GetMapping("/{id}")
    public ResponseEntity<Match> getMatch(@PathVariable String id) {
        return ResponseEntity.ok(matchResolverService.resolveMatch(id));
    }

    @GetMapping("/{id}/balls")
    public ResponseEntity<Map<String, List<BallEvent>>> getBalls(
            @PathVariable String id,
            @RequestParam(name = "since", defaultValue = "0") Long since
    ) {
        Match match = matchResolverService.resolveMatch(id);
        List<BallEvent> balls = ballEventRepository.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(
                match.getId(),
                since == null ? 0L : since
        );
        return ResponseEntity.ok(Map.of("balls", balls));
    }

    @PostMapping
    public ResponseEntity<Match> createMatch(@Valid @RequestBody Match match) {
        match.setId(null);

        if (match.getCurrentSeq() == null) {
            match.setCurrentSeq(0L);
        }

        String status = match.getStatus();
        if (status == null || status.isBlank()) {
            match.setStatus("UPCOMING");
        } else {
            String normalizedStatus = status.trim().toUpperCase();
            if (!VALID_STATUSES.contains(normalizedStatus)) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "status must be one of: LIVE, COMPLETED, UPCOMING"
                );
            }
            match.setStatus(normalizedStatus);
        }

        Match saved = matchRepository.save(match);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @PostMapping("/{id}/balls")
    public ResponseEntity<BallEventBroadcast> recordBall(
            @PathVariable String id,
            @Valid @RequestBody CreateBallEventRequest request
    ) {
        Match match = matchResolverService.resolveMatch(id);
        BallEventBroadcast broadcast = matchLiveService.recordBallEvent(
                match.getId(),
                request.runs(),
                request.isWicket(),
                request.extraType(),
                request.commentary()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(broadcast);
    }

    @PostMapping("/{id}/simulate")
    public ResponseEntity<Map<String, Object>> simulateAlias(
            @PathVariable String id,
            @RequestBody(required = false) Map<String, Object> body
    ) {
        Match match = matchResolverService.resolveMatch(id);
        boolean shouldStop = body != null && "stop".equalsIgnoreCase(String.valueOf(body.get("action")));
        if (shouldStop) {
            matchSimulatorService.stopSimulation(match.getId());
            return ResponseEntity.ok(Map.of(
                    "matchId", match.getId(),
                    "simulating", false
            ));
        }
        Match started = matchSimulatorService.startSimulation(match.getId());
        return ResponseEntity.ok(Map.of(
                "matchId", started.getId(),
                "simulating", true,
                "status", started.getStatus()
        ));
    }

    @PostMapping("/{id}/simulate/start")
    public ResponseEntity<Map<String, Object>> startSimulation(@PathVariable String id) {
        Match match = matchResolverService.resolveMatch(id);
        Match started = matchSimulatorService.startSimulation(match.getId());
        return ResponseEntity.ok(Map.of(
                "matchId", started.getId(),
                "simulating", true,
                "status", started.getStatus()
        ));
    }

    @PostMapping("/{id}/simulate/stop")
    public ResponseEntity<Map<String, Object>> stopSimulation(@PathVariable String id) {
        Match match = matchResolverService.resolveMatch(id);
        matchSimulatorService.stopSimulation(match.getId());
        return ResponseEntity.ok(Map.of(
                "matchId", match.getId(),
                "simulating", false
        ));
    }

    @GetMapping("/{id}/simulate/status")
    public ResponseEntity<Map<String, Object>> getSimulationStatus(@PathVariable String id) {
        Match match = matchResolverService.resolveMatch(id);
        return ResponseEntity.ok(Map.of(
                "matchId", match.getId(),
                "simulating", matchSimulatorService.isSimulating(match.getId())
        ));
    }
}
