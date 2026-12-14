package com.wjh.knowledge.compilation.user.utils;

import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.UUID;

/**
 * @author wjh
 * @description Redis限流工具类
 * @date 2026/12/14
 */
@Component
public class RedisLimitUtil {

    private StringRedisTemplate stringRedisTemplate;

    public RedisLimitUtil(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    private static final DefaultRedisScript<Long> RATE_LIMIT_SCRIPT;

    static {
        RATE_LIMIT_SCRIPT = new DefaultRedisScript<>();
        RATE_LIMIT_SCRIPT.setLocation(new ClassPathResource("rate_limiting.lua"));
        RATE_LIMIT_SCRIPT.setResultType(Long.class);
    }

    public Long checkIsLimit(String key, Integer limit, String window) {
        try {
            String requestId = UUID.randomUUID().toString().substring(0, 16);
            long now = System.currentTimeMillis();
            return this.stringRedisTemplate.execute(
                    RATE_LIMIT_SCRIPT,
                    Collections.singletonList(key),
                    String.valueOf(now),
                    window,
                    String.valueOf(limit),
                    requestId
            );
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
