package com.pitchside.backend.service;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.pitchside.backend.entity.Match;
import com.pitchside.backend.repository.MatchRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MatchSimulatorServiceTest {

    @Mock
    private MatchRepository matchRepository;

    @Mock
    private MatchLiveService matchLiveService;

    @InjectMocks
    private MatchSimulatorService simulatorService;

    @Test
    void startSimulateAndStopLifecycleWorks() {
        Match match = Match.builder()
                .id(7L)
                .title("ENG vs NZ")
                .status("UPCOMING")
                .teamA("ENG")
                .teamB("NZ")
                .currentSeq(0L)
                .build();

        when(matchRepository.findById(7L)).thenReturn(Optional.of(match));
        when(matchRepository.save(any(Match.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThat(simulatorService.isSimulating(7L)).isFalse();

        Match started = simulatorService.startSimulation(7L);
        assertThat(started.getStatus()).isEqualTo("LIVE");
        assertThat(started.getScoreA()).isEqualTo("0/0");
        assertThat(started.getOversA()).isEqualTo("0.0");
        assertThat(simulatorService.isSimulating(7L)).isTrue();

        simulatorService.simulateNextBalls();
        verify(matchLiveService).recordBallEvent(eq(7L), anyInt(), anyBoolean(), any(), anyString());

        simulatorService.stopSimulation(7L);
        assertThat(simulatorService.isSimulating(7L)).isFalse();
    }

    @Test
    void simulateNextBallsDoesNothingWhenNoMatchesActive() {
        simulatorService.simulateNextBalls();
        verify(matchLiveService, never()).recordBallEvent(any(), anyInt(), anyBoolean(), any(), anyString());
    }
}
