package com.wjh.knowledge.compilation.chat.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wjh.knowledge.compilation.chat.exception.ChatException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class ChatAuthService {
    private final StringRedisTemplate redis;
    private final ObjectMapper json;

    @Value("${chat.token-idle-minutes:30}")
    private long idleMinutes;

    public long httpUser(String authorization) {
        if (authorization == null || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw ChatException.unauthorized();
        }
        return authenticate(authorization.substring(7).trim(), false);
    }

    // 登录态沿用网关和 User 的 Redis 键。心跳和被动接收消息不延长登录有效期。
    public long authenticate(String token, boolean renew) {
        if (token == null || token.length() > 2048 || !token.matches("[A-Za-z0-9._~+/-]+=*")) {
            throw ChatException.unauthorized();
        }
        String key = "user:login:token:" + token;
        String value = redis.opsForValue().get(key);
        if (value == null) throw ChatException.unauthorized();
        try {
            JsonNode user = json.readTree(value);
            long id = user == null ? 0 : Long.parseLong(user.path("id").asText());
            if (id <= 0 || (renew && !Boolean.TRUE.equals(redis.expire(key, idleMinutes, TimeUnit.MINUTES)))) {
                throw ChatException.unauthorized();
            }
            return id;
        } catch (IOException | NumberFormatException invalid) {
            throw ChatException.unauthorized();
        }
    }
}
