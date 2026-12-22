package com.pitchside.backend.service;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import tools.jackson.databind.ObjectMapper;

import com.pitchside.backend.entity.BallEvent;
import com.pitchside.backend.entity.Match;
import com.pitchside.backend.repository.BallEventRepository;
import com.pitchside.backend.websocket.MatchRawWebSocketHandler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AiServiceTest {

    private final AiService aiService = new AiService(
            "",
            "gemini-2.0-flash",
            new ObjectMapper(),
            mock(BallEventRepository.class),
            mock(SimpMessagingTemplate.class),
            mock(MatchRawWebSocketHandler.class)
    );

    @Test
    void localModerationBlocksAbusiveTextAndAllowsCleanText() {
        assertThat(aiService.isAbusive("What a brilliant cover drive!")).isFalse();
        assertThat(aiService.isAbusive("Stop being such an idiot")).isTrue();
    }

    @Test
    void groundedFallbackAnswersFromStoredDataAndRefusesUnknownFacts() {
        Match match = Match.builder()
                .id(1L)
                .title("IND vs AUS - Live Demo T20")
                .status("LIVE")
                .teamA("IND")
                .teamB("AUS")
                .scoreA("10/0")
                .oversA("0.2")
                .runs(10)
                .wickets(0)
                .runRate(30.0)
                .build();
        List<BallEvent> balls = List.of(
                BallEvent.builder().seq(1L).overNumber("0.1").runs(4).commentary("FOUR!").build(),
                BallEvent.builder().seq(2L).overNumber("0.2").runs(6).commentary("SIX!").build()
        );

        String scoreAnswer = aiService.answerMatchQuestion(match, balls, "What is the current score?");
        assertThat(scoreAnswer).contains("10/0").contains("0.2");

        String boundaryAnswer = aiService.answerMatchQuestion(match, balls, "How many fours and sixes?");
        assertThat(boundaryAnswer).contains("1 fours").contains("1 sixes");

        String refuseAnswer = aiService.answerMatchQuestion(match, balls, "Who is batting right now?");
        assertThat(refuseAnswer.toLowerCase()).contains("does not contain");
    }
}
