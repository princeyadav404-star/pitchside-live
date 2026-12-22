package com.pitchside.backend.service;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.pitchside.backend.entity.Match;
import com.pitchside.backend.entity.Prediction;
import com.pitchside.backend.entity.User;
import com.pitchside.backend.repository.PredictionRepository;
import com.pitchside.backend.repository.UserRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PredictionServiceTest {

    @Mock
    private MatchResolverService matchResolverService;

    @Mock
    private PredictionRepository predictionRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private PredictionService predictionService;

    @Test
    void calculatesExactAdjacentAndMissPoints() {
        assertThat(PredictionService.bucketForRuns(4)).isEqualTo("0-5");
        assertThat(PredictionService.bucketForRuns(8)).isEqualTo("6-10");
        assertThat(PredictionService.bucketForRuns(14)).isEqualTo("11+");

        assertThat(PredictionService.calculatePoints("6-10", "6-10")).isEqualTo(10);
        assertThat(PredictionService.calculatePoints("0-5", "6-10")).isEqualTo(3);
        assertThat(PredictionService.calculatePoints("6-10", "11+")).isEqualTo(3);
        assertThat(PredictionService.calculatePoints("0-5", "11+")).isEqualTo(0);
    }

    @Test
    void locksPredictionOnceOverHasStartedAndScoresCompletedOver() {
        Match inProgress = Match.builder().id(1L).innings(1).legalBalls(7).build();
        when(matchResolverService.resolveMatch("1")).thenReturn(inProgress);

        // Over 2 has started (legalBalls = 7), so predicting over 2 returns 409.
        assertThatThrownBy(() -> predictionService.submitPrediction("1", 10L, 1, 2, "6-10"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));

        // Invalid bucket returns 400.
        assertThatThrownBy(() -> predictionService.submitPrediction("1", 10L, 1, 3, "99+"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));

        Prediction pExact = Prediction.builder().matchId(1L).userId(1L).innings(1).overNumber(1).bucket("6-10").build();
        Prediction pAdj = Prediction.builder().matchId(1L).userId(2L).innings(1).overNumber(1).bucket("11+").build();
        when(predictionRepository.findByMatchIdAndInningsAndOverNumberAndScoredFalse(1L, 1, 1))
                .thenReturn(List.of(pExact, pAdj));
        when(predictionRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        List<Prediction> scored = predictionService.scoreCompletedOver(1L, 1, 1, 8);
        assertThat(scored.get(0).getPointsAwarded()).isEqualTo(10);
        assertThat(scored.get(0).isScored()).isTrue();
        assertThat(scored.get(1).getPointsAwarded()).isEqualTo(3);

        when(predictionRepository.findByMatchId(1L)).thenReturn(scored);
        when(userRepository.findAllById(any())).thenReturn(List.of(
                User.builder().id(1L).name("Alice").build(),
                User.builder().id(2L).name("Bob").build()
        ));

        var board = predictionService.getLeaderboard("1");
        assertThat(board).hasSize(2);
        assertThat(board.get(0).name()).isEqualTo("Alice");
        assertThat(board.get(0).totalPoints()).isEqualTo(10);
        assertThat(board.get(0).correctCount()).isEqualTo(1);
        assertThat(board.get(1).totalPoints()).isEqualTo(3);
    }
}
