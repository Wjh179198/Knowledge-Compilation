package com.wjh.knowledge.compilation.article.client;

import com.wjh.knowledge.compilation.article.dto.ArticleAudiencePage;
import com.wjh.knowledge.compilation.article.result.Result;
import com.wjh.knowledge.compilation.article.vo.client.ActivityEvent;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@FeignClient(name = "Knowledge-Compilation-User")
public interface UserAudienceClient {

    @GetMapping("/internal/users/{viewerId}/verified-followees")
    List<Long> verifiedFollowees(@PathVariable("viewerId") long viewerId);

    @GetMapping("/internal/users/{authorId}/article-audience")
    ArticleAudiencePage getAudience(@PathVariable("authorId") long authorId, @RequestParam("cursor") long cursor);

    @GetMapping("/internal/users/{authorId}/article-count")
    Long getArticleCount(@PathVariable("authorId") long authorId);

    @PostMapping("/internal/users/{authorId}/article-count/increment")
    void incrementArticleCount(@PathVariable("authorId") long authorId);

    @PostMapping("/internal/users/addActivity")
    Result<Long> insertActivity (@RequestBody ActivityEvent activityEvent);
}
