package com.pitchside.backend.service;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.pitchside.backend.dto.BallEventBroadcast;
import com.pitchside.backend.entity.BallEvent;
import com.pitchside.backend.entity.Match;
import com.pitchside.backend.repository.BallEventRepository;
import com.pitchside.backend.repository.MatchRepository;
import com.pitchside.backend.websocket.MatchRawWebSocketHandler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MatchLiveServiceTest {

    @Mock
    private MatchRepository matchRepository;

    @Mock
    private BallEventRepository ballEventRepository;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @Mock
    private MatchRawWebSocketHandler rawWebSocketHandler;

    @Mock
    private PredictionService predictionService;

    @Mock
    private AiService aiService;

    @InjectMocks
    private MatchLiveService matchLiveService;

    @Test
    void recordBallEventTracksLegalBallsRunRateScoresOverAndBroadcasts() {
        Match match = Match.builder()
                .id(1L)
                .title("IND vs AUS")
                .status("LIVE")
                .teamA("IND")
                .teamB("AUS")
                .innings(1)
                .currentSeq(0L)
                .build();

        when(matchRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(match));
        when(ballEventRepository.save(any(BallEvent.class))).thenAnswer(inv -> inv.getArgument(0));
        when(matchRepository.save(any(Match.class))).thenAnswer(inv -> inv.getArgument(0));
        when(ballEventRepository.findTop12ByMatchIdOrderBySeqDesc(1L)).thenReturn(List.of(
                BallEvent.builder().seq(8L).overNumber("0.6").runs(4).build(),
                BallEvent.builder().seq(7L).overNumber("0.5").runs(2).extraType("NO_BALL").build(),
                BallEvent.builder().seq(6L).overNumber("0.5").runs(1).extraType("WIDE").build(),
                BallEvent.builder().seq(5L).overNumber("0.5").runs(1).build(),
                BallEvent.builder().seq(4L).overNumber("0.4").runs(1).build(),
                BallEvent.builder().seq(3L).overNumber("0.3").runs(1).build(),
                BallEvent.builder().seq(2L).overNumber("0.2").runs(1).build(),
                BallEvent.builder().seq(1L).overNumber("0.1").runs(1).build()
        ));

        for (int i = 1; i <= 5; i++) {
            BallEventBroadcast res = matchLiveService.recordBallEvent(1L, 1, false, null, "Single");
            assertThat(res.ballEvent().getOverNumber()).isEqualTo("0." + i);
            assertThat(res.match().getOversA()).isEqualTo("0." + i);
            assertThat(res.match().getLegalBalls()).isEqualTo(i);
        }

        BallEventBroadcast wide = matchLiveService.recordBallEvent(1L, 1, false, "wide", "Wide ball");
        assertThat(wide.ballEvent().getExtraType()).isEqualTo("WIDE");
        assertThat(wide.match().getOversA()).isEqualTo("0.5");
        assertThat(wide.match().getLegalBalls()).isEqualTo(5);
        assertThat(wide.match().getRuns()).isEqualTo(6);

        BallEventBroadcast noBall = matchLiveService.recordBallEvent(1L, 2, false, "NO_BALL", "No ball");
        assertThat(noBall.match().getOversA()).isEqualTo("0.5");
        assertThat(noBall.match().getRuns()).isEqualTo(8);

        BallEventBroadcast sixth = matchLiveService.recordBallEvent(1L, 4, false, null, "FOUR!");
        assertThat(sixth.ballEvent().getOverNumber()).isEqualTo("0.6");
        assertThat(sixth.match().getOversA()).isEqualTo("1.0");
        assertThat(sixth.match().getScoreA()).isEqualTo("12/0");
        assertThat(sixth.match().getRunRate()).isEqualTo(12.0);
        verify(predictionService).scoreCompletedOver(1L, 1, 1, 12);

        BallEventBroadcast seventh = matchLiveService.recordBallEvent(1L, 0, true, null, "OUT!");
        assertThat(seventh.ballEvent().getOverNumber()).isEqualTo("1.1");
        assertThat(seventh.ballEvent().isWicket()).isTrue();
        assertThat(seventh.match().getScoreA()).isEqualTo("12/1");

        verify(messagingTemplate).convertAndSend(eq("/topic/matches/1"), eq(seventh));
        verify(rawWebSocketHandler).broadcastBall(eq(1L), eq(seventh.ballEvent()), eq(seventh.match()));
        verify(aiService).generateBallCommentaryAsync(any(), eq(1L), eq(seventh.ballEvent()));
    }

    @Test
    void recordBallEventThrowsNotFoundWhenMatchMissing() {
        when(matchRepository.findByIdForUpdate(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> matchLiveService.recordBallEvent(99L, 1, false, null, "Single"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND));
    }
}
