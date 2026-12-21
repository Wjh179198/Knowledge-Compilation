package com.wjh.knowledge.compilation.article.interceptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wjh.knowledge.compilation.article.context.UserContext;
import com.wjh.knowledge.compilation.article.dto.UserContextDTO;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.AsyncHandlerInterceptor;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;

public class ArticleLoginInterceptor implements AsyncHandlerInterceptor {

    private static final String USER_CONTEXT_HEADER = "X-User-Context";

    private final ObjectMapper objectMapper;

    public ArticleLoginInterceptor(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String header = request.getHeader(USER_CONTEXT_HEADER);
        if (header == null || header.trim().isEmpty()) {
            return true;
        }

        UserContextDTO user;
        try {
            user = objectMapper.readValue(header, UserContextDTO.class);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "用户上下文格式无效");
        }
        if (user == null || user.getId() == null || user.getId() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "用户上下文缺少有效的用户 ID");
        }
        UserContext.setUserContext(user);
        return true;
    }

    @Override
    public void afterConcurrentHandlingStarted(HttpServletRequest request, HttpServletResponse response, Object handler) {
        UserContext.removeUserContext();
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, @Nullable Exception ex) {
        UserContext.removeUserContext();
    }
}
