package com.wjh.knowledge.compilation.chat.websocket;

import com.wjh.knowledge.compilation.chat.exception.ChatException;
import com.wjh.knowledge.compilation.chat.service.ChatAuthService;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Slf4j
@Component
@RequiredArgsConstructor
public class ChatSessions {
    public static final CloseStatus UNAUTHORIZED = new CloseStatus(4401, "Unauthorized");
    private final ChatAuthService auth;
    private final ConcurrentMap<String, Connection> connections = new ConcurrentHashMap<>();
    // 一个账号可能同时打开多个标签页，每个连接独立鉴权、独立移除。
    private final ConcurrentMap<Long, Map<String, Connection>> online = new ConcurrentHashMap<>();

    public static class Connection {
        private final WebSocketSession socket;
        private volatile long lastActive = System.currentTimeMillis();
        private String token;
        @Getter private volatile Long userId;

        Connection(WebSocketSession socket) {
            this.socket = new ConcurrentWebSocketSessionDecorator(socket, 10000, 256 * 1024);
        }
    }

    public void opened(WebSocketSession session) {
        session.setTextMessageSizeLimit(32768);
        connections.put(session.getId(), new Connection(session));
    }

    public Connection get(WebSocketSession session) {
        return connections.get(session.getId());
    }

    public void bind(Connection client, String token, long userId, String confirmation) {
        synchronized (client) {
            if (connections.get(client.socket.getId()) != client || !client.socket.isOpen()) return;
            client.token = token;
            client.userId = userId;
            send(client, confirmation);
            if (connections.get(client.socket.getId()) != client) return;
            online.compute(userId, (id, tabs) -> {
                if (tabs == null) tabs = new ConcurrentHashMap<>();
                tabs.put(client.socket.getId(), client);
                return tabs;
            });
        }
    }

    public void check(Connection client, boolean renew) {
        if (client.userId == null || auth.authenticate(client.token, renew) != client.userId) {
            throw ChatException.unauthorized();
        }
        client.lastActive = System.currentTimeMillis();
    }

    public void send(Connection client, String payload) {
        try {
            client.socket.sendMessage(new TextMessage(payload));
        } catch (IOException | RuntimeException failed) {
            close(client, CloseStatus.SERVER_ERROR);
        }
    }

    public void push(long userId, Connection exclude, String payload) {
        Map<String, Connection> tabs = online.get(userId);
        if (tabs == null) return;
        for (Connection client : tabs.values()) {
            if (client == exclude) continue;
            try {
                check(client, false);
                send(client, payload);
            } catch (ChatException expired) {
                close(client, UNAUTHORIZED);
            } catch (RuntimeException failure) {
                // 一条连接失败不影响已提交的消息和其他在线设备。
                close(client, CloseStatus.SERVER_ERROR);
            }
        }
    }

    public void remove(Connection client) {
        if (client == null) return;
        synchronized (client) {
            String key = client.socket.getId();
            if (!connections.remove(key, client) || client.userId == null) return;
            online.computeIfPresent(client.userId, (user, tabs) -> {
                tabs.remove(key, client);
                return tabs.isEmpty() ? null : tabs;
            });
        }
    }

    public void close(Connection client, CloseStatus status) {
        if (client == null) return;
        remove(client);
        try {
            client.socket.close(status);
        } catch (IOException | RuntimeException failed) {
            log.debug("关闭私聊连接失败 {}", client.socket.getId());
        }
    }

    @Scheduled(fixedDelay = 2000)
    public void reapIdle() {
        long now = System.currentTimeMillis();
        for (Connection client : connections.values()) {
            long timeout = client.userId == null ? 10000L : 65000L;
            if (now - client.lastActive > timeout) close(client, CloseStatus.SESSION_NOT_RELIABLE);
        }
    }
}
