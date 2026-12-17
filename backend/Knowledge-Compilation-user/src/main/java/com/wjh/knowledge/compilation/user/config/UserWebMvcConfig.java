package com.wjh.knowledge.compilation.user.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wjh.knowledge.compilation.user.interceptor.UserLoginInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class UserWebMvcConfig implements WebMvcConfigurer {

    private final ObjectMapper objectMapper;

    public UserWebMvcConfig(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new UserLoginInterceptor(objectMapper))
                .addPathPatterns("/knowledge/compilation/user/**", "/knowledge/compilation/common/upload");
    }
}
