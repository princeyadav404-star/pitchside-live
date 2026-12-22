package com.pitchside.backend.service;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.pitchside.backend.entity.Match;
import com.pitchside.backend.repository.MatchRepository;

@Service
@RequiredArgsConstructor
@Slf4j
public class MatchSimulatorService {

    private static final List<String> DOT_COMMENTARY = List.of(
            "Tight length on off stump, defended solidly back to the bowler.",
            "Sharp swing away! Beaten outside off, no run.",
            "Driven straight to mid-off, well fielded for a dot.",
            "Good bounce, tucked to short leg with no space to steal a single."
    );
    private static final List<String> ONE_COMMENTARY = List.of(
            "Pushed gently into the gap at cover for a quick single.",
            "Worked off the pads to square leg, rotates the strike.",
            "Guided down to third man for an easy run.",
            "Flicked neatly through mid-wicket, just one."
    );
    private static final List<String> TWO_COMMENTARY = List.of(
            "Punched into deep extra cover, they scamper back for two!",
            "Glanced fine past the keeper, comfortable brace.",
            "Driven through the covers, good running brings a couple."
    );
    private static final List<String> THREE_COMMENTARY = List.of(
            "Timed into the vast gap at deep mid-wicket, excellent running for three!",
            "Caressed past point, chases all the way to the rope — saved! Three runs."
    );
    private static final List<String> FOUR_COMMENTARY = List.of(
            "FOUR! Cracked through extra cover with textbook timing!",
            "FOUR! Short and wide, slapped ruthlessly past backward point!",
            "FOUR! Glorious straight drive, races away across the outfield!",
            "FOUR! Pulled hard in front of square, no chance for the fielder!"
    );
    private static final List<String> SIX_COMMENTARY = List.of(
            "SIX! Massive strike over long-on, deep into the stands!",
            "SIX! Cleared the front leg and launched it high over cow corner!",
            "SIX! Picked up effortlessly off the pads, sails well over fine leg!"
    );
    private static final List<String> WICKET_COMMENTARY = List.of(
            "WICKET! Clean bowled! Rattles the top of off stump!",
            "WICKET! Edged and taken sharply by the wicketkeeper!",
            "WICKET! Lofted straight to long-on, safe hands in the deep!",
            "WICKET! Trapped plumb in front, up goes the umpire's finger!"
    );
    private static final List<String> WIDE_COMMENTARY = List.of(
            "Wide ball! Drifts down the leg side, umpire stretches the arms.",
            "Wide! Too far outside the tramline, extra run conceded."
    );

    private final Set<Long> activeSimulations = ConcurrentHashMap.newKeySet();
    private final MatchRepository matchRepository;
    private final MatchLiveService matchLiveService;

    public Match startSimulation(Long matchId) {
        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Match not found: " + matchId
                ));

        match.setStatus("LIVE");
        if (match.getScoreA() == null || match.getScoreA().isBlank()) {
            match.setScoreA("0/0");
        }
        if (match.getOversA() == null || match.getOversA().isBlank()) {
            match.setOversA("0.0");
        }
        if (match.getRuns() == null) {
            match.setRuns(0);
        }
        if (match.getWickets() == null) {
            match.setWickets(0);
        }
        if (match.getLegalBalls() == null) {
            match.setLegalBalls(0);
        }
        if (match.getInnings() == null || match.getInnings() < 1) {
            match.setInnings(1);
        }
        if (match.getRunRate() == null) {
            match.setRunRate(0.0);
        }
        Match saved = matchRepository.save(match);
        activeSimulations.add(matchId);
        log.info("Started live simulation for match {}", matchId);
        return saved;
    }

    public void stopSimulation(Long matchId) {
        activeSimulations.remove(matchId);
        log.info("Stopped live simulation for match {}", matchId);
    }

    public boolean isSimulating(Long matchId) {
        return activeSimulations.contains(matchId);
    }

    @Scheduled(fixedRate = 3000)
    public void simulateNextBalls() {
        for (Long matchId : activeSimulations) {
            try {
                SimulatedDelivery delivery = generateRandomDelivery();
                matchLiveService.recordBallEvent(
                        matchId,
                        delivery.runs(),
                        delivery.isWicket(),
                        delivery.extraType(),
                        delivery.commentary()
                );
            } catch (ResponseStatusException ex) {
                if (ex.getStatusCode() == HttpStatus.NOT_FOUND) {
                    log.warn("Match {} no longer exists; stopping simulation", matchId);
                    activeSimulations.remove(matchId);
                } else {
                    log.error("Failed to simulate ball for match {}: {}", matchId, ex.getReason());
                }
            } catch (Exception ex) {
                log.error("Unexpected error simulating ball for match {}", matchId, ex);
            }
        }
    }

    private SimulatedDelivery generateRandomDelivery() {
        int roll = ThreadLocalRandom.current().nextInt(100);
        if (roll < 25) {
            return new SimulatedDelivery(0, false, null, pickRandom(DOT_COMMENTARY));
        } else if (roll < 55) {
            return new SimulatedDelivery(1, false, null, pickRandom(ONE_COMMENTARY));
        } else if (roll < 67) {
            return new SimulatedDelivery(2, false, null, pickRandom(TWO_COMMENTARY));
        } else if (roll < 70) {
            return new SimulatedDelivery(3, false, null, pickRandom(THREE_COMMENTARY));
        } else if (roll < 82) {
            return new SimulatedDelivery(4, false, null, pickRandom(FOUR_COMMENTARY));
        } else if (roll < 88) {
            return new SimulatedDelivery(6, false, null, pickRandom(SIX_COMMENTARY));
        } else if (roll < 94) {
            return new SimulatedDelivery(0, true, null, pickRandom(WICKET_COMMENTARY));
        } else {
            return new SimulatedDelivery(1, false, "WIDE", pickRandom(WIDE_COMMENTARY));
        }
    }

    private static String pickRandom(List<String> options) {
        return options.get(ThreadLocalRandom.current().nextInt(options.size()));
    }

    private record SimulatedDelivery(int runs, boolean isWicket, String extraType, String commentary) {
    }
}
