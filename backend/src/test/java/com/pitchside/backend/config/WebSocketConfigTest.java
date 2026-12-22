package com.pitchside.backend.config;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.web.HttpRequestHandler;
import org.springframework.web.servlet.handler.SimpleUrlHandlerMapping;
import org.springframework.web.socket.config.annotation.WebMvcStompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;
import org.springframework.web.socket.messaging.SubProtocolWebSocketHandler;
import org.springframework.web.socket.server.support.WebSocketHttpRequestHandler;
import org.springframework.web.socket.sockjs.support.SockJsHttpRequestHandler;

import com.pitchside.backend.websocket.MatchRawWebSocketHandler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class WebSocketConfigTest {

    @Test
    void registersRawHandlerOnWsAtOrder0AndSockJsOnWsWildcard() {
        MatchRawWebSocketHandler rawHandler = mock(MatchRawWebSocketHandler.class);
        SubProtocolWebSocketHandler webSocketHandler = mock(SubProtocolWebSocketHandler.class);
        WebSocketTransportRegistration transport = new WebSocketTransportRegistration();
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.initialize();

        try {
            WebSocketConfig config = new WebSocketConfig(rawHandler);

            SimpleUrlHandlerMapping rawMapping = config.rawMatchWebSocketHandlerMapping();
            assertThat(rawMapping.getOrder()).isEqualTo(0);
            assertThat((HttpRequestHandler) rawMapping.getUrlMap().get("/ws"))
                    .isInstanceOf(WebSocketHttpRequestHandler.class);

            WebMvcStompEndpointRegistry registry = new WebMvcStompEndpointRegistry(
                    webSocketHandler,
                    transport,
                    scheduler
            );
            config.registerStompEndpoints(registry);

            SimpleUrlHandlerMapping stompMapping = (SimpleUrlHandlerMapping) registry.getHandlerMapping();
            Map<String, ?> urlMap = stompMapping.getUrlMap();

            assertThat(urlMap).containsKey("/ws/**");
            assertThat(urlMap).containsKey("/ws-raw");
            assertThat((HttpRequestHandler) urlMap.get("/ws/**")).isInstanceOf(SockJsHttpRequestHandler.class);
            assertThat((HttpRequestHandler) urlMap.get("/ws-raw")).isInstanceOf(WebSocketHttpRequestHandler.class);
        } finally {
            scheduler.shutdown();
        }
    }
}
