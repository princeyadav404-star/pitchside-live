package com.pitchside.backend.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.pitchside.backend.entity.ChatMessage;
import com.pitchside.backend.entity.Match;
import com.pitchside.backend.entity.Role;
import com.pitchside.backend.repository.ChatMessageRepository;
import com.pitchside.backend.security.AuthenticatedUser;
import com.pitchside.backend.websocket.MatchRawWebSocketHandler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatServiceTest {

    @Mock
    private MatchResolverService matchResolverService;

    @Mock
    private ChatMessageRepository chatMessageRepository;

    @Mock
    private AiService aiService;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @Mock
    private MatchRawWebSocketHandler rawWebSocketHandler;

    @InjectMocks
    private ChatService chatService;

    @Test
    void enforces5MessagesPer10SecondsRateLimit() {
        Match match = Match.builder().id(1L).build();
        AuthenticatedUser fan = new AuthenticatedUser(10L, "fan@example.com", "Fan", Role.FAN);
        when(matchResolverService.resolveMatch("1")).thenReturn(match);
        when(aiService.isAbusive(any())).thenReturn(false);
        when(chatMessageRepository.save(any(ChatMessage.class))).thenAnswer(inv -> inv.getArgument(0));

        for (int i = 0; i < 5; i++) {
            chatService.postMessage("1", fan, "Great shot #" + i);
        }

        assertThatThrownBy(() -> chatService.postMessage("1", fan, "Too fast"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
    }

    @Test
    void rejectsAbusiveMessageWith422AndDoesNotSaveOrBroadcast() {
        Match match = Match.builder().id(1L).build();
        AuthenticatedUser fan = new AuthenticatedUser(20L, "fan2@example.com", "Fan2", Role.FAN);
        when(matchResolverService.resolveMatch("1")).thenReturn(match);
        when(aiService.isAbusive("you idiot")).thenReturn(true);

        assertThatThrownBy(() -> chatService.postMessage("1", fan, "you idiot"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(422));

        verify(chatMessageRepository, never()).save(any());
        verify(messagingTemplate, never()).convertAndSend(eq("/topic/matches/1/chat"), any(Object.class));
        verify(rawWebSocketHandler, never()).broadcastChat(eq(1L), any());
    }
}
