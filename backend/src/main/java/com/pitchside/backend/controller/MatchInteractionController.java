package com.pitchside.backend.controller;

import java.util.List;
import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.pitchside.backend.entity.BallEvent;
import com.pitchside.backend.entity.ChatMessage;
import com.pitchside.backend.entity.Match;
import com.pitchside.backend.entity.Prediction;
import com.pitchside.backend.repository.BallEventRepository;
import com.pitchside.backend.security.AuthenticatedUser;
import com.pitchside.backend.service.AiService;
import com.pitchside.backend.service.ChatService;
import com.pitchside.backend.service.MatchResolverService;
import com.pitchside.backend.service.PredictionService;
import com.pitchside.backend.service.PredictionService.LeaderboardEntry;

@RestController
@RequestMapping("/api/matches")
@RequiredArgsConstructor
public class MatchInteractionController {

    private final PredictionService predictionService;
    private final ChatService chatService;
    private final MatchResolverService matchResolverService;
    private final BallEventRepository ballEventRepository;
    private final AiService aiService;

    @PostMapping("/{id}/predictions")
    public ResponseEntity<Prediction> submitPrediction(
            @PathVariable String id,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody PredictionRequest request
    ) {
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        Prediction saved = predictionService.submitPrediction(
                id,
                user.userId(),
                request.innings(),
                request.over(),
                request.bucket()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @GetMapping("/{id}/leaderboard")
    public ResponseEntity<List<LeaderboardEntry>> getLeaderboard(@PathVariable String id) {
        return ResponseEntity.ok(predictionService.getLeaderboard(id));
    }

    @GetMapping("/{id}/chat")
    public ResponseEntity<List<ChatMessage>> getChat(@PathVariable String id) {
        return ResponseEntity.ok(chatService.getRecentMessages(id));
    }

    @PostMapping("/{id}/chat")
    public ResponseEntity<ChatMessage> postChat(
            @PathVariable String id,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody ChatRequest request
    ) {
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        ChatMessage saved = chatService.postMessage(id, user, request.text());
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @PostMapping("/{id}/ask")
    public ResponseEntity<Map<String, String>> askMatch(
            @PathVariable String id,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody AskRequest request
    ) {
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        Match match = matchResolverService.resolveMatch(id);
        List<BallEvent> balls = ballEventRepository.findByMatchIdOrderBySeqAsc(match.getId());
        String answer = aiService.answerMatchQuestion(match, balls, request.question());
        return ResponseEntity.ok(Map.of("answer", answer));
    }

    public record PredictionRequest(
            @Min(1) int innings,
            @Min(1) int over,
            @NotBlank String bucket
    ) {
    }

    public record ChatRequest(@NotBlank String text) {
    }

    public record AskRequest(@NotBlank String question) {
    }
}
