package com.wjh.knowledge.compilation.gateway.filter;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONException;
import com.alibaba.fastjson.serializer.SerializerFeature;
import com.wjh.knowledge.compilation.gateway.context.UserContextDTO;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.factory.AbstractGatewayFilterFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * @author wjh
 * @description Token验证网关过滤器工厂
 * @date 2026/12/15
 */
@Component
@ConfigurationProperties(prefix = "knowledge-compilation-gateway.auth")
public class TokenValidateGatewayFilterFactory
        extends AbstractGatewayFilterFactory<TokenValidateGatewayFilterFactory.Config> {

    public static final String USER_CONTEXT_HEADER = "X-User-Context";

    private static final String TOKEN_KEY_PREFIX = "user:login:token:";
    private static final String ARTICLE_LIST_PATH = "/knowledge/compilation/article/list";
    private static final Pattern ARTICLE_DETAIL_PATH = Pattern.compile("/knowledge/compilation/article/[1-9][0-9]{0,18}");

    private static final Pattern BEARER = Pattern.compile("Bearer +([A-Za-z0-9._~+/-]+=*)",
            Pattern.CASE_INSENSITIVE);

    private final StringRedisTemplate redis;

    private Set<String> whitelist = Collections.emptySet();

    private long tokenIdleTimeoutMinutes = 30;

    public TokenValidateGatewayFilterFactory(StringRedisTemplate redis) {
        super(Config.class);
        this.redis = redis;
    }

    public void setWhitelist(Set<String> whitelist) {
        this.whitelist = new HashSet<>(whitelist);
    }

    public void setTokenIdleTimeoutMinutes(long tokenIdleTimeoutMinutes) {
        if (tokenIdleTimeoutMinutes <= 0) {
            throw new IllegalArgumentException("Token idle timeout must be positive");
        }
        this.tokenIdleTimeoutMinutes = tokenIdleTimeoutMinutes;
    }

    @Override
    public GatewayFilter apply(Config config) {
        return (exchange, chain) -> {
            ServerHttpRequest request = exchange.getRequest().mutate()
                    .headers(headers -> headers.remove(USER_CONTEXT_HEADER))
                    .build();
            if (allowsAnonymous(request)) {
                return chain.filter(exchange.mutate().request(request).build());
            }

            String token = readToken(request);
            if (token == null) {
                return reject(exchange, HttpStatus.UNAUTHORIZED, "请先登录");
            }

            // Redis 查询和续期都在工作线程执行。
            return Mono.fromCallable(() -> loadAndRenewContext(token))
                    .subscribeOn(Schedulers.elastic())
                    .onErrorResume(error -> reject(exchange, HttpStatus.SERVICE_UNAVAILABLE, "认证服务暂时不可用")
                            .then(Mono.<String>empty()))
                    .flatMap(context -> {
                        if (context.isEmpty()) {
                            return reject(exchange, HttpStatus.UNAUTHORIZED, "登录凭证无效或已过期");
                        }
                        ServerHttpRequest authenticated = request.mutate()
                                .headers(headers -> headers.set(USER_CONTEXT_HEADER, context))
                                .build();
                        return chain.filter(exchange.mutate().request(authenticated).build());
                    });
        };
    }

    private boolean allowsAnonymous(ServerHttpRequest request) {
        if (HttpMethod.GET.equals(request.getMethod())) {
            // 浏览器 WebSocket 由 Chat 在首帧验证令牌，其他 GET 仍需原有鉴权。
            if ("/knowledge/compilation/user/chat/ws".equals(request.getURI().getRawPath())
                    && "websocket".equalsIgnoreCase(request.getHeaders().getUpgrade())) {
                return true;
            }
            return ARTICLE_DETAIL_PATH.matcher(request.getURI().getRawPath()).matches()
                    && !request.getHeaders().containsKey(HttpHeaders.AUTHORIZATION);
        }
        if (!HttpMethod.POST.equals(request.getMethod())) {
            return false;
        }
        String path = request.getURI().getRawPath();
        if (ARTICLE_LIST_PATH.equals(path)) {
            return !request.getHeaders().containsKey(HttpHeaders.AUTHORIZATION);
        }
        return whitelist.contains(path);
    }

    private String readToken(ServerHttpRequest request) {
        List<String> values = request.getHeaders().get(HttpHeaders.AUTHORIZATION);
        if (values == null || values.size() != 1) {
            return null;
        }
        Matcher matcher = BEARER.matcher(values.get(0));
        return matcher.matches() ? matcher.group(1) : null;
    }

    private String loadAndRenewContext(String token) {
        String key = TOKEN_KEY_PREFIX + token;
        String storedContext = redis.opsForValue().get(key);
        if (storedContext == null) {
            return "";
        }
        String context = toContextHeader(storedContext);
        if (context.isEmpty()) {
            return "";
        }
        // 只更新现存键的过期时间。读完后若恰好注销或过期，续期失败并拒绝本次请求。
        return Boolean.TRUE.equals(redis.expire(key, tokenIdleTimeoutMinutes, TimeUnit.MINUTES))
                ? context : "";
    }

    private String toContextHeader(String storedContext) {
        try {
            UserContextDTO context = JSON.parseObject(storedContext, UserContextDTO.class);
            if (context == null || context.getId() == null || context.getId() <= 0) {
                return "";
            }
            // 将非 ASCII 字符转义，保证中文昵称可通过 HTTP 请求头传递。
            return JSON.toJSONString(context, SerializerFeature.BrowserCompatible, SerializerFeature.WriteMapNullValue);
        } catch (JSONException invalidContext) {
            return "";
        }
    }

    private Mono<Void> reject(ServerWebExchange exchange, HttpStatus status, String message) {
        exchange.getResponse().setStatusCode(status);
        HttpHeaders headers = exchange.getResponse().getHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON_UTF8);
        if (status == HttpStatus.UNAUTHORIZED) {
            headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        byte[] body = ("{\"code\":" + status.value() + ",\"msg\":\"" + message + "\",\"data\":null}")
                .getBytes(StandardCharsets.UTF_8);
        return exchange.getResponse().writeWith(Mono.just(exchange.getResponse().bufferFactory().wrap(body)));
    }

    public static class Config {
    }
}
