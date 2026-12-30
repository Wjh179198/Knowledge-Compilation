package com.wjh.knowledge.compilation.article.client;

import com.wjh.knowledge.compilation.article.dto.ArticleAudiencePage;
import com.wjh.knowledge.compilation.article.result.Result;
import com.wjh.knowledge.compilation.article.vo.client.ActivityEvent;
import com.wjh.knowledge.compilation.article.vo.client.UserAccountVO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@FeignClient(name = "Knowledge-Compilation-User")
public interface UserAudienceClient {

    @GetMapping("/internal/users/{authorId}/article-author")
    Map<String, String> articleAuthor(@PathVariable("authorId") long authorId);

    @GetMapping("/internal/users/{viewerId}/verified-followees")
    List<Long> verifiedFollowees(@PathVariable("viewerId") long viewerId);

    @GetMapping("/internal/users/{authorId}/article-audience")
    ArticleAudiencePage getAudience(@PathVariable("authorId") long authorId, @RequestParam("cursor") long cursor);

    @GetMapping("/internal/users/{authorId}/article-count")
    Long getArticleCount(@PathVariable("authorId") long authorId);

    @PostMapping("/internal/users/{authorId}/article-count/increment")
    void incrementArticleCount(@PathVariable("authorId") long authorId);

    @PostMapping("/internal/users/{authorId}/article-count/decrement")
    void decrementArticleCount(@PathVariable("authorId") long authorId);

    @PostMapping("/internal/users/addActivity")
    Result<Long> insertActivity (@RequestBody ActivityEvent activityEvent);

    @DeleteMapping("/internal/users/{userId}/articles/{articleId}/activities/{actionType}")
    void deleteArticleActivity(@PathVariable("userId") long userId, @PathVariable("articleId") long articleId,
                               @PathVariable("actionType") int actionType);

    @GetMapping("/internal/users/{userId}/info")
    Result<UserAccountVO> getUserInfo(@PathVariable("userId") Long userId);

    @GetMapping("/internal/users/{userId}/followers")
    Result<List<Long>> getFollowers(@PathVariable("userId") Long userId);
}
