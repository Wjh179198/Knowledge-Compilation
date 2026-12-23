package com.wjh.knowledge.compilation.article.client;

import com.wjh.knowledge.compilation.article.dto.ArticleAudiencePage;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(name = "Knowledge-Compilation-User")
public interface UserAudienceClient {

    @GetMapping("/internal/users/{authorId}/article-audience")
    ArticleAudiencePage getAudience(@PathVariable("authorId") long authorId, @RequestParam("cursor") long cursor);

    @GetMapping("/internal/users/{authorId}/article-count")
    Long getArticleCount(@PathVariable("authorId") long authorId);

    @PostMapping("/internal/users/{authorId}/article-count/increment")
    void incrementArticleCount(@PathVariable("authorId") long authorId);
}
