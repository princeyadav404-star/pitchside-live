package com.pitchside.backend.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.pitchside.backend.entity.Match;
import com.pitchside.backend.entity.Prediction;
import com.pitchside.backend.entity.User;
import com.pitchside.backend.repository.PredictionRepository;
import com.pitchside.backend.repository.UserRepository;

@Service
@RequiredArgsConstructor
public class PredictionService {

    public static final List<String> BUCKET_ORDER = List.of("0-5", "6-10", "11+");
    private static final Set<String> VALID_BUCKETS = Set.of("0-5", "6-10", "11+");

    private final MatchResolverService matchResolverService;
    private final PredictionRepository predictionRepository;
    private final UserRepository userRepository;

    @Transactional
    public Prediction submitPrediction(String matchIdOrSlug, Long userId, int innings, int overNumber, String bucket) {
        String normalizedBucket = bucket == null ? "" : bucket.trim();
        if (!VALID_BUCKETS.contains(normalizedBucket)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "bucket must be one of: 0-5, 6-10, 11+"
            );
        }
        if (innings < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "innings must be >= 1");
        }
        if (overNumber < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "over must be >= 1");
        }

        Match match = matchResolverService.resolveMatch(matchIdOrSlug);
        int currentInnings = match.getInnings() == null ? 1 : match.getInnings();
        int legalBalls = match.getLegalBalls() == null ? 0 : match.getLegalBalls();

        // Lock prediction once the innings has passed or the target over has started.
        int startedOvers = legalBalls == 0 ? 0 : ((legalBalls - 1) / 6) + 1;
        if (innings < currentInnings || (innings == currentInnings && overNumber <= startedOvers)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Over " + overNumber + " of innings " + innings + " has already started"
            );
        }

        if (predictionRepository.existsByMatchIdAndUserIdAndInningsAndOverNumber(
                match.getId(), userId, innings, overNumber)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Prediction already submitted for innings " + innings + " over " + overNumber
            );
        }

        Prediction prediction = Prediction.builder()
                .matchId(match.getId())
                .userId(userId)
                .innings(innings)
                .overNumber(overNumber)
                .bucket(normalizedBucket)
                .pointsAwarded(0)
                .scored(false)
                .build();
        return predictionRepository.save(prediction);
    }

    @Transactional
    public List<Prediction> scoreCompletedOver(Long matchId, int innings, int completedOverNumber, int overRuns) {
        List<Prediction> pending = predictionRepository
                .findByMatchIdAndInningsAndOverNumberAndScoredFalse(matchId, innings, completedOverNumber);
        if (pending.isEmpty()) {
            return List.of();
        }
        String actualBucket = bucketForRuns(overRuns);
        for (Prediction prediction : pending) {
            prediction.setPointsAwarded(calculatePoints(prediction.getBucket(), actualBucket));
            prediction.setScored(true);
        }
        return predictionRepository.saveAll(pending);
    }

    public List<LeaderboardEntry> getLeaderboard(String matchIdOrSlug) {
        Match match = matchResolverService.resolveMatch(matchIdOrSlug);
        List<Prediction> predictions = predictionRepository.findByMatchId(match.getId());
        Map<Long, int[]> statsByUser = new HashMap<>();

        for (Prediction p : predictions) {
            int[] stats = statsByUser.computeIfAbsent(p.getUserId(), k -> new int[2]);
            stats[0] += p.getPointsAwarded();
            if (p.isScored() && p.getPointsAwarded() == 10) {
                stats[1] += 1;
            }
        }

        Map<Long, String> names = new HashMap<>();
        if (!statsByUser.isEmpty()) {
            for (User user : userRepository.findAllById(statsByUser.keySet())) {
                names.put(user.getId(), user.getName());
            }
        }

        List<LeaderboardEntry> board = new ArrayList<>();
        for (Map.Entry<Long, int[]> entry : statsByUser.entrySet()) {
            Long uid = entry.getKey();
            int[] stats = entry.getValue();
            board.add(new LeaderboardEntry(
                    uid,
                    names.getOrDefault(uid, "Fan #" + uid),
                    stats[0],
                    stats[1]
            ));
        }

        board.sort(Comparator.comparingInt(LeaderboardEntry::totalPoints).reversed()
                .thenComparing(Comparator.comparingInt(LeaderboardEntry::correctCount).reversed())
                .thenComparingLong(LeaderboardEntry::userId));
        return board;
    }

    public static String bucketForRuns(int runs) {
        if (runs <= 5) {
            return "0-5";
        }
        if (runs <= 10) {
            return "6-10";
        }
        return "11+";
    }

    public static int calculatePoints(String predictedBucket, String actualBucket) {
        int pIdx = BUCKET_ORDER.indexOf(predictedBucket);
        int aIdx = BUCKET_ORDER.indexOf(actualBucket);
        if (pIdx < 0 || aIdx < 0) {
            return 0;
        }
        int distance = Math.abs(pIdx - aIdx);
        if (distance == 0) {
            return 10;
        }
        if (distance == 1) {
            return 3;
        }
        return 0;
    }

    public record LeaderboardEntry(Long userId, String name, int totalPoints, int correctCount) {
    }
}
