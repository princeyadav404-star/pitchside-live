package com.pitchside.backend.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import com.pitchside.backend.dto.BallEventBroadcast;
import com.pitchside.backend.entity.BallEvent;
import com.pitchside.backend.entity.Match;
import com.pitchside.backend.repository.BallEventRepository;
import com.pitchside.backend.repository.MatchRepository;
import com.pitchside.backend.websocket.MatchRawWebSocketHandler;

@Service
@RequiredArgsConstructor
@Slf4j
public class MatchLiveService {

    private static final Set<String> NON_LEGAL_EXTRAS = Set.of("WIDE", "NO_BALL");

    private final MatchRepository matchRepository;
    private final BallEventRepository ballEventRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final MatchRawWebSocketHandler rawWebSocketHandler;
    private final PredictionService predictionService;
    private final AiService aiService;

    @Transactional
    public BallEventBroadcast recordBallEvent(
            Long matchId,
            int runs,
            boolean isWicket,
            String extraType,
            String commentary
    ) {
        if (runs < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "runs must be >= 0");
        }

        Match match = matchRepository.findByIdForUpdate(matchId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Match not found: " + matchId
                ));

        // If this is the looping demo match and 20 overs already completed, start a fresh innings
        // while keeping currentSeq monotonically increasing so WebSocket clients stay synchronized.
        int existingLegalBalls = resolveLegalBalls(match);
        int currentInnings = match.getInnings() == null || match.getInnings() < 1 ? 1 : match.getInnings();
        int[] score = resolveScore(match);

        if (MatchResolverService.DEMO_SLUG.equalsIgnoreCase(match.getSlug())
                && (existingLegalBalls >= 120 || score[1] >= 10)) {
            existingLegalBalls = 0;
            score = new int[]{0, 0};
            currentInnings = currentInnings >= 2 ? 1 : currentInnings + 1;
        }

        String normalizedExtra = normalizeExtraType(extraType);
        boolean isLegalBall = normalizedExtra == null || !NON_LEGAL_EXTRAS.contains(normalizedExtra);

        long nextSeq = (match.getCurrentSeq() == null ? 0L : match.getCurrentSeq()) + 1;
        int updatedLegalBalls = isLegalBall ? existingLegalBalls + 1 : existingLegalBalls;

        String ballOverNumber = isLegalBall
                ? formatBallEventOver(updatedLegalBalls)
                : formatMatchOvers(existingLegalBalls);
        String updatedMatchOvers = formatMatchOvers(updatedLegalBalls);

        int updatedRuns = score[0] + runs;
        int updatedWickets = score[1] + (isWicket ? 1 : 0);
        String updatedScore = updatedRuns + "/" + updatedWickets;
        double runRate = calculateRunRate(updatedRuns, updatedLegalBalls);

        BallEvent ballEvent = BallEvent.builder()
                .matchId(matchId)
                .seq(nextSeq)
                .overNumber(ballOverNumber)
                .runs(runs)
                .isWicket(isWicket)
                .extraType(normalizedExtra)
                .commentary(commentary)
                .build();
        BallEvent savedBall = ballEventRepository.save(ballEvent);

        match.setCurrentSeq(nextSeq);
        match.setScoreA(updatedScore);
        match.setOversA(updatedMatchOvers);
        match.setRuns(updatedRuns);
        match.setWickets(updatedWickets);
        match.setLegalBalls(updatedLegalBalls);
        match.setInnings(currentInnings);
        match.setRunRate(runRate);
        Match savedMatch = matchRepository.save(match);

        // Score any pending predictions when an over completes (6th legal ball).
        if (isLegalBall && updatedLegalBalls % 6 == 0) {
            int completedOverNumber = updatedLegalBalls / 6;
            int overRuns = computeCompletedOverRuns(matchId, savedBall);
            predictionService.scoreCompletedOver(matchId, currentInnings, completedOverNumber, overRuns);
        }

        BallEventBroadcast payload = new BallEventBroadcast(savedBall, savedMatch);
        afterCommit(() -> {
            messagingTemplate.convertAndSend("/topic/matches/" + matchId, payload);
            rawWebSocketHandler.broadcastBall(matchId, savedBall, savedMatch);
            aiService.generateBallCommentaryAsync(savedBall.getId(), matchId, savedBall);
        });

        log.debug("Recorded ball seq={} ({}) for match {}: {} ({} ov, RR={})",
                nextSeq, ballOverNumber, matchId, updatedScore, updatedMatchOvers, runRate);
        return payload;
    }

    private int computeCompletedOverRuns(Long matchId, BallEvent justSavedBall) {
        List<BallEvent> recent = ballEventRepository.findTop12ByMatchIdOrderBySeqDesc(matchId);
        int total = 0;
        boolean foundCurrent = false;
        for (BallEvent ball : recent) {
            if (!foundCurrent) {
                if (ball.getSeq().equals(justSavedBall.getSeq())) {
                    foundCurrent = true;
                    total += ball.getRuns();
                }
                continue;
            }
            if (ball.getOverNumber() != null && ball.getOverNumber().endsWith(".6")) {
                break;
            }
            total += ball.getRuns();
        }
        return foundCurrent ? total : justSavedBall.getRuns();
    }

    private void afterCommit(Runnable task) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }

    private static int resolveLegalBalls(Match match) {
        if (match.getLegalBalls() != null && match.getLegalBalls() > 0) {
            return match.getLegalBalls();
        }
        return parseOversToLegalBalls(match.getOversA());
    }

    private static int[] resolveScore(Match match) {
        if ((match.getRuns() != null && match.getRuns() > 0)
                || (match.getWickets() != null && match.getWickets() > 0)) {
            return new int[]{
                    match.getRuns() == null ? 0 : match.getRuns(),
                    match.getWickets() == null ? 0 : match.getWickets()
            };
        }
        return parseScore(match.getScoreA());
    }

    private static String normalizeExtraType(String extraType) {
        if (extraType == null || extraType.isBlank()) {
            return null;
        }
        return extraType.trim().toUpperCase();
    }

    static double calculateRunRate(int runs, int legalBalls) {
        if (legalBalls <= 0) {
            return 0.0;
        }
        double overs = legalBalls / 6.0;
        return BigDecimal.valueOf(runs / overs)
                .setScale(2, RoundingMode.HALF_UP)
                .doubleValue();
    }

    static int parseOversToLegalBalls(String overs) {
        if (overs == null || overs.isBlank()) {
            return 0;
        }
        String trimmed = overs.trim();
        int dotIndex = trimmed.indexOf('.');
        try {
            if (dotIndex < 0) {
                return Math.max(0, Integer.parseInt(trimmed) * 6);
            }
            int completedOvers = Integer.parseInt(trimmed.substring(0, dotIndex));
            int ballsInOver = Integer.parseInt(trimmed.substring(dotIndex + 1));
            return Math.max(0, completedOvers * 6 + ballsInOver);
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    static String formatBallEventOver(int legalBallCount) {
        int completedOvers = (legalBallCount - 1) / 6;
        int ballInOver = ((legalBallCount - 1) % 6) + 1;
        return completedOvers + "." + ballInOver;
    }

    static String formatMatchOvers(int totalLegalBalls) {
        int completedOvers = totalLegalBalls / 6;
        int ballsInOver = totalLegalBalls % 6;
        return completedOvers + "." + ballsInOver;
    }

    static int[] parseScore(String score) {
        if (score == null || score.isBlank()) {
            return new int[]{0, 0};
        }
        String[] parts = score.trim().split("/");
        try {
            int runs = Integer.parseInt(parts[0].trim());
            int wickets = parts.length > 1 ? Integer.parseInt(parts[1].trim()) : 0;
            return new int[]{Math.max(0, runs), Math.max(0, wickets)};
        } catch (NumberFormatException ex) {
            return new int[]{0, 0};
        }
    }
}
