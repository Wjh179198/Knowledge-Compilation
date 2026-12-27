package com.wjh.knowledge.compilation.user.service;

import com.alibaba.fastjson.JSON;
import com.wjh.knowledge.compilation.user.constant.RedisKeyConstant;
import com.wjh.knowledge.compilation.user.mapper.NotificationMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import javax.annotation.PreDestroy;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;

@Service
@Slf4j
@RequiredArgsConstructor
public class NotificationStreamService {
    private final NotificationMapper notificationMapper;
    private final StringRedisTemplate redis;
    private final ThreadPoolExecutor threadPoolExecutor;
    // 单实例部署。每个标签页持有独立连接，断开其中一条不会影响同账号的其他页面。
    private final Map<Long, Set<Client>> clients = new ConcurrentHashMap<>();

    @RequiredArgsConstructor
    private static class Client {
        final String sessionKey;
        final SseEmitter emitter = new SseEmitter(0L);
    }

    public SseEmitter connect(Long userId, String token) {
        Client client = new Client(RedisKeyConstant.USER_LOGIN_TOKEN_KEY + token);
        if (!active(userId, client)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        Runnable cleanup = () -> remove(userId, client);
        client.emitter.onCompletion(cleanup);
        client.emitter.onTimeout(cleanup);
        client.emitter.onError(error -> cleanup.run());
        clients.compute(userId, (id, group) -> {
            if (group == null) group = ConcurrentHashMap.newKeySet();
            group.add(client);
            return group;
        });
        // 立即写出首帧，让 Fetch 在没有新通知时也能完成建连。
        send(userId, client, SseEmitter.event().comment("connected"));
        return client.emitter;
    }

    private boolean active(Long userId, Client client) {
        // 长连接不会再次经过网关。检查会话但不因心跳延长登录有效期。
        String session = redis.opsForValue().get(client.sessionKey);
        return session != null && userId.equals(JSON.parseObject(session).getLong("id"));
    }

    private void remove(Long userId, Client client) {
        clients.computeIfPresent(userId, (id, group) -> {
            group.remove(client);
            return group.isEmpty() ? null : group;
        });
    }

    public void publish(Long receiverId, Long notificationId) {
        dispatch(receiverId, notificationId, "NEW");
    }

    public void publishRead(Long receiverId, Long notificationId) {
        dispatch(receiverId, notificationId, notificationId == null ? "READ_ALL" : "READ");
    }

    @Scheduled(fixedDelay = 20000)
    public void heartbeat() {
        clients.keySet().forEach(userId -> dispatch(userId, null, null));
    }

    private void dispatch(Long userId, Long notificationId, String action) {
        Set<Client> group = clients.get(userId);
        if (group == null) return;
        try {
            // 慢连接不能阻塞 Kafka 消费线程。推送失败时浏览器重连并重新读取未读数。
            threadPoolExecutor.execute(() -> {
                if (group.isEmpty()) return;
                try {
                    Map<String, Object> data = action == null ? null : payload(userId, notificationId, action);
                    for (Client client : group) {
                        if (!active(userId, client)) {
                            close(userId, client);
                            continue;
                        }
                        send(userId, client, data == null ? SseEmitter.event().comment("ping")
                                : SseEmitter.event().name("notification").data(data, MediaType.APPLICATION_JSON));
                    }
                } catch (RuntimeException e) {
                    log.warn("实时通知暂时不可用 userId={}", userId, e);
                    group.forEach(client -> close(userId, client));
                }
            });
        } catch (RejectedExecutionException e) {
            log.warn("实时通知任务被拒绝 userId={}", userId);
        }
    }

    private Map<String, Object> payload(Long userId, Long notificationId, String action) {
        Map<String, Object> data = new HashMap<>();
        data.put("type", "NOTIFICATION");
        data.put("action", action);
        data.put("notificationId", notificationId == null ? null : notificationId.toString());
        data.put("unreadCount", redis.opsForSet().size(RedisKeyConstant.USER_NOTIFICATION_KEY + userId.toString()));
        return data;
    }

    private void send(Long userId, Client client, SseEmitter.SseEventBuilder event) {
        try {
            client.emitter.send(event);
        } catch (IOException | IllegalStateException disconnected) {
            remove(userId, client);
        }
    }

    private void close(Long userId, Client client) {
        remove(userId, client);
        client.emitter.complete();
    }

    @PreDestroy
    public void shutdown() {
        clients.forEach((userId, group) -> group.forEach(client -> close(userId, client)));
    }
}
