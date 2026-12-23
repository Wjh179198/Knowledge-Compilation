package com.wjh.knowledge.compilation.article.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wjh.knowledge.compilation.article.interceptor.ArticleLoginInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class ArticleWebMvcConfig implements WebMvcConfigurer {

    private final ObjectMapper objectMapper;

    public ArticleWebMvcConfig(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new ArticleLoginInterceptor(objectMapper))
                .addPathPatterns("/knowledge/compilation/article/**")
                .excludePathPatterns("/knowledge/compilation/article/list");
    }
}
