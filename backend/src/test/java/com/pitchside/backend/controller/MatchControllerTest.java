package com.pitchside.backend.controller;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.pitchside.backend.dto.BallEventBroadcast;
import com.pitchside.backend.entity.BallEvent;
import com.pitchside.backend.entity.Match;
import com.pitchside.backend.repository.BallEventRepository;
import com.pitchside.backend.repository.MatchRepository;
import com.pitchside.backend.service.MatchLiveService;
import com.pitchside.backend.service.MatchResolverService;
import com.pitchside.backend.service.MatchSimulatorService;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class MatchControllerTest {

    @Mock
    private MatchRepository matchRepository;

    @Mock
    private BallEventRepository ballEventRepository;

    @Mock
    private MatchLiveService matchLiveService;

    @Mock
    private MatchSimulatorService matchSimulatorService;

    @Mock
    private MatchResolverService matchResolverService;

    @InjectMocks
    private MatchController matchController;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(matchController).build();
    }

    @Test
    void getBallsReturnsBallsObjectForDemoSlug() throws Exception {
        Match demo = Match.builder().id(1L).slug("demo").title("Demo").status("LIVE").build();
        BallEvent b1 = BallEvent.builder().id(10L).matchId(1L).seq(1L).overNumber("0.1").runs(4).build();
        when(matchResolverService.resolveMatch("demo")).thenReturn(demo);
        when(ballEventRepository.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(1L, 0L))
                .thenReturn(List.of(b1));

        mockMvc.perform(get("/api/matches/demo/balls?since=0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balls[0].seq").value(1))
                .andExpect(jsonPath("$.balls[0].overNumber").value("0.1"))
                .andExpect(jsonPath("$.balls[0].runs").value(4));
    }

    @Test
    void recordBallEndpointCreatesAndReturnsBroadcastPayload() throws Exception {
        Match match = Match.builder()
                .id(1L)
                .title("IND vs AUS")
                .status("LIVE")
                .teamA("IND")
                .teamB("AUS")
                .scoreA("4/0")
                .oversA("0.1")
                .currentSeq(1L)
                .build();
        BallEvent ball = BallEvent.builder()
                .id(10L)
                .matchId(1L)
                .seq(1L)
                .overNumber("0.1")
                .runs(4)
                .isWicket(false)
                .commentary("FOUR!")
                .build();

        when(matchResolverService.resolveMatch("1")).thenReturn(match);
        when(matchLiveService.recordBallEvent(1L, 4, false, null, "FOUR!"))
                .thenReturn(new BallEventBroadcast(ball, match));

        mockMvc.perform(post("/api/matches/1/balls")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"runs": 4, "isWicket": false, "commentary": "FOUR!"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ballEvent.overNumber").value("0.1"))
                .andExpect(jsonPath("$.ballEvent.runs").value(4))
                .andExpect(jsonPath("$.ballEvent.isWicket").value(false))
                .andExpect(jsonPath("$.match.scoreA").value("4/0"))
                .andExpect(jsonPath("$.match.currentSeq").value(1));
    }

    @Test
    void simulatorControlEndpointsWork() throws Exception {
        Match live = Match.builder().id(5L).status("LIVE").build();
        when(matchResolverService.resolveMatch("5")).thenReturn(live);
        when(matchSimulatorService.startSimulation(5L)).thenReturn(live);
        when(matchSimulatorService.isSimulating(5L)).thenReturn(true);

        mockMvc.perform(post("/api/matches/5/simulate/start"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matchId").value(5))
                .andExpect(jsonPath("$.simulating").value(true))
                .andExpect(jsonPath("$.status").value("LIVE"));

        mockMvc.perform(post("/api/matches/5/simulate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.simulating").value(true));

        mockMvc.perform(get("/api/matches/5/simulate/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matchId").value(5))
                .andExpect(jsonPath("$.simulating").value(true));

        mockMvc.perform(post("/api/matches/5/simulate/stop"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matchId").value(5))
                .andExpect(jsonPath("$.simulating").value(false));

        verify(matchSimulatorService).stopSimulation(5L);
    }
}
