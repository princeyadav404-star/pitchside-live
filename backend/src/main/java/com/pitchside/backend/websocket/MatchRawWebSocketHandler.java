package com.pitchside.backend.websocket;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.ObjectMapper;

import com.pitchside.backend.entity.BallEvent;
import com.pitchside.backend.entity.ChatMessage;
import com.pitchside.backend.entity.Match;
import com.pitchside.backend.repository.BallEventRepository;
import com.pitchside.backend.service.MatchResolverService;

@Component
@RequiredArgsConstructor
@Slf4j
public class MatchRawWebSocketHandler extends TextWebSocketHandler {

    private final MatchResolverService matchResolverService;
    private final BallEventRepository ballEventRepository;
    private final ObjectMapper objectMapper;

    private final ConcurrentHashMap<Long, Set<WebSocketSession>> matchSessions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> sessionToMatchId = new ConcurrentHashMap<>();

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        Map<String, String> query = parseQueryParams(session.getUri());
        String rawMatchId = query.getOrDefault("matchId", MatchResolverService.DEMO_SLUG);
        long since = parseLongOrDefault(query.get("since"), 0L);

        Match match;
        try {
            match = matchResolverService.resolveMatch(rawMatchId);
        } catch (Exception ex) {
            session.close(CloseStatus.POLICY_VIOLATION.withReason("Match not found: " + rawMatchId));
            return;
        }

        Long matchId = match.getId();
        sessionToMatchId.put(session.getId(), matchId);
        matchSessions.computeIfAbsent(matchId, k -> ConcurrentHashMap.newKeySet()).add(session);

        // Immediately replay missed balls with seq > since in ascending order.
        List<BallEvent> missed = ballEventRepository.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(matchId, since);
        for (BallEvent ball : missed) {
            sendJson(session, toBallPayload(ball, match));
        }
        log.debug("Raw WS client {} connected to match {} (since={}, replayed={})",
                session.getId(), matchId, since, missed.size());
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Long matchId = sessionToMatchId.remove(session.getId());
        if (matchId != null) {
            Set<WebSocketSession> sessions = matchSessions.get(matchId);
            if (sessions != null) {
                sessions.remove(session);
                if (sessions.isEmpty()) {
                    matchSessions.remove(matchId, sessions);
                }
            }
        }
    }

    public void broadcastBall(Long matchId, BallEvent ball, Match match) {
        Set<WebSocketSession> sessions = matchSessions.get(matchId);
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        String json = toJson(toBallPayload(ball, match));
        broadcastJson(matchId, sessions, json);
    }

    public void broadcastChat(Long matchId, ChatMessage chatMessage) {
        Set<WebSocketSession> sessions = matchSessions.get(matchId);
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "chat");
        payload.put("id", chatMessage.getId());
        payload.put("matchId", chatMessage.getMatchId());
        payload.put("userId", chatMessage.getUserId());
        payload.put("userName", chatMessage.getUserName());
        payload.put("text", chatMessage.getText());
        payload.put("createdAt", chatMessage.getCreatedAt());
        broadcastJson(matchId, sessions, toJson(payload));
    }

    public void broadcastAiCommentary(Long matchId, Long ballId, Long seq, String aiCommentary) {
        Set<WebSocketSession> sessions = matchSessions.get(matchId);
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "ai_commentary");
        payload.put("ballId", ballId);
        payload.put("seq", seq);
        payload.put("aiCommentary", aiCommentary);
        broadcastJson(matchId, sessions, toJson(payload));
    }

    private void broadcastJson(Long matchId, Set<WebSocketSession> sessions, String json) {
        TextMessage message = new TextMessage(json);
        for (WebSocketSession session : sessions) {
            if (!session.isOpen()) {
                sessions.remove(session);
                sessionToMatchId.remove(session.getId());
                continue;
            }
            try {
                synchronized (session) {
                    session.sendMessage(message);
                }
            } catch (IOException ex) {
                log.debug("Failed to send raw WS message to session {} for match {}: {}",
                        session.getId(), matchId, ex.getMessage());
                sessions.remove(session);
                sessionToMatchId.remove(session.getId());
            }
        }
    }

    private void sendJson(WebSocketSession session, Map<String, Object> payload) {
        if (!session.isOpen()) {
            return;
        }
        try {
            String json = toJson(payload);
            synchronized (session) {
                session.sendMessage(new TextMessage(json));
            }
        } catch (IOException ex) {
            log.debug("Failed to replay raw WS message to session {}: {}", session.getId(), ex.getMessage());
        }
    }

    private String toJson(Map<String, Object> payload) {
        return objectMapper.writeValueAsString(payload);
    }

    static Map<String, Object> toBallPayload(BallEvent ball, Match match) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "ball");
        payload.put("id", ball.getId());
        payload.put("matchId", ball.getMatchId());
        payload.put("seq", ball.getSeq());
        payload.put("overNumber", ball.getOverNumber());
        payload.put("runs", ball.getRuns());
        payload.put("isWicket", ball.isWicket());
        payload.put("extraType", ball.getExtraType());
        payload.put("commentary", ball.getCommentary());
        payload.put("aiCommentary", ball.getAiCommentary());
        payload.put("createdAt", ball.getCreatedAt());

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("id", match.getId());
        summary.put("slug", match.getSlug());
        summary.put("title", match.getTitle());
        summary.put("status", match.getStatus());
        summary.put("teamA", match.getTeamA());
        summary.put("teamB", match.getTeamB());
        summary.put("scoreA", match.getScoreA());
        summary.put("oversA", match.getOversA());
        summary.put("runs", match.getRuns());
        summary.put("wickets", match.getWickets());
        summary.put("legalBalls", match.getLegalBalls());
        summary.put("innings", match.getInnings());
        summary.put("runRate", match.getRunRate());
        summary.put("currentSeq", match.getCurrentSeq());

        payload.put("match", summary);
        return payload;
    }

    static Map<String, String> parseQueryParams(URI uri) {
        Map<String, String> result = new LinkedHashMap<>();
        if (uri == null || uri.getRawQuery() == null || uri.getRawQuery().isBlank()) {
            return result;
        }
        for (String pair : uri.getRawQuery().split("&")) {
            int idx = pair.indexOf('=');
            if (idx > 0) {
                String key = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8);
                String val = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
                result.put(key, val);
            } else if (!pair.isBlank()) {
                result.put(URLDecoder.decode(pair, StandardCharsets.UTF_8), "");
            }
        }
        return result;
    }

    private static long parseLongOrDefault(String value, long defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }
}
