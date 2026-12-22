package com.pitchside.backend.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.pitchside.backend.entity.ChatMessage;
import com.pitchside.backend.entity.Match;
import com.pitchside.backend.repository.ChatMessageRepository;
import com.pitchside.backend.security.AuthenticatedUser;
import com.pitchside.backend.websocket.MatchRawWebSocketHandler;

@Service
@RequiredArgsConstructor
public class ChatService {

    private static final int MAX_MESSAGES_PER_WINDOW = 5;
    private static final Duration RATE_LIMIT_WINDOW = Duration.ofSeconds(10);

    private final MatchResolverService matchResolverService;
    private final ChatMessageRepository chatMessageRepository;
    private final AiService aiService;
    private final SimpMessagingTemplate messagingTemplate;
    private final MatchRawWebSocketHandler rawWebSocketHandler;

    private final ConcurrentHashMap<Long, Deque<Instant>> userMessageWindows = new ConcurrentHashMap<>();

    public List<ChatMessage> getRecentMessages(String matchIdOrSlug) {
        Match match = matchResolverService.resolveMatch(matchIdOrSlug);
        List<ChatMessage> recent = new ArrayList<>(
                chatMessageRepository.findTop50ByMatchIdOrderByIdDesc(match.getId())
        );
        Collections.reverse(recent);
        return recent;
    }

    public ChatMessage postMessage(String matchIdOrSlug, AuthenticatedUser user, String rawText) {
        String text = rawText == null ? "" : rawText.trim();
        if (text.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "text must not be blank");
        }
        if (text.length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "text must be <= 500 characters");
        }

        Match match = matchResolverService.resolveMatch(matchIdOrSlug);

        checkRateLimit(user.userId(), Instant.now());

        if (aiService.isAbusive(text)) {
            throw new ResponseStatusException(
                    HttpStatus.valueOf(422),
                    "Message rejected by moderation filter"
            );
        }

        ChatMessage message = ChatMessage.builder()
                .matchId(match.getId())
                .userId(user.userId())
                .userName(user.name())
                .text(text)
                .build();
        ChatMessage saved = chatMessageRepository.save(message);

        messagingTemplate.convertAndSend("/topic/matches/" + match.getId() + "/chat", saved);
        rawWebSocketHandler.broadcastChat(match.getId(), saved);
        return saved;
    }

    void checkRateLimit(Long userId, Instant now) {
        Deque<Instant> window = userMessageWindows.computeIfAbsent(userId, k -> new ArrayDeque<>());
        Instant cutoff = now.minus(RATE_LIMIT_WINDOW);
        synchronized (window) {
            while (!window.isEmpty() && !window.peekFirst().isAfter(cutoff)) {
                window.pollFirst();
            }
            if (window.size() >= MAX_MESSAGES_PER_WINDOW) {
                throw new ResponseStatusException(
                        HttpStatus.TOO_MANY_REQUESTS,
                        "Rate limit exceeded: max 5 messages per 10 seconds"
                );
            }
            window.addLast(now);
        }
    }
}
