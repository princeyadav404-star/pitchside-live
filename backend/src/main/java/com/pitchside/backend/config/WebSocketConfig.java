package com.pitchside.backend.config;

import java.util.List;
import java.util.Map;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.servlet.handler.SimpleUrlHandlerMapping;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;
import org.springframework.web.socket.server.support.OriginHandshakeInterceptor;
import org.springframework.web.socket.server.support.WebSocketHttpRequestHandler;

import com.pitchside.backend.websocket.MatchRawWebSocketHandler;

@Configuration
@EnableWebSocketMessageBroker
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final MatchRawWebSocketHandler matchRawWebSocketHandler;

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic");
        registry.setApplicationDestinationPrefixes("/app");
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        // Dedicated SockJS endpoint on /ws/** (disable session cookies so cross-origin
        // requests work cleanly with wildcard origin patterns).
        registry.addEndpoint("/ws")
                .setAllowedOriginPatterns("*")
                .withSockJS()
                .setSessionCookieNeeded(false);

        // Separate raw STOMP WebSocket endpoint so it never conflicts with SockJS /ws/info.
        registry.addEndpoint("/ws-raw")
                .setAllowedOriginPatterns("*");
    }

    /**
     * Higher-priority mapping for exact `/ws` (e.g. `/ws?matchId=demo&since=0`)
     * routed to the native TextWebSocketHandler, while `/ws/info` and `/ws/**`
     * continue routing cleanly to SockJS STOMP.
     */
    @Bean
    public SimpleUrlHandlerMapping rawMatchWebSocketHandlerMapping() {
        WebSocketHttpRequestHandler handler = new WebSocketHttpRequestHandler(
                matchRawWebSocketHandler,
                new DefaultHandshakeHandler()
        );
        OriginHandshakeInterceptor originInterceptor = new OriginHandshakeInterceptor();
        originInterceptor.setAllowedOriginPatterns(List.of("*"));
        handler.setHandshakeInterceptors(List.of(originInterceptor));

        SimpleUrlHandlerMapping mapping = new SimpleUrlHandlerMapping();
        mapping.setOrder(0);
        mapping.setUrlMap(Map.of("/ws", handler));
        return mapping;
    }
}
