package com.wjh.knowledge.compilation.user.controller;

import com.wjh.knowledge.compilation.user.dto.ArticleAudiencePage;
import com.wjh.knowledge.compilation.user.entity.ActivityEvent;
import com.wjh.knowledge.compilation.user.entity.UserAccount;
import com.wjh.knowledge.compilation.user.enums.ActivityTargetType;
import com.wjh.knowledge.compilation.user.enums.ActivityTypeEnum;
import com.wjh.knowledge.compilation.user.mapper.ActivityEventMapper;
import com.wjh.knowledge.compilation.user.mapper.UserAccountMapper;
import com.wjh.knowledge.compilation.user.mapper.UserFollowMapper;
import com.wjh.knowledge.compilation.user.mapper.UserStatsMapper;
import com.wjh.knowledge.compilation.user.result.Result;
import com.wjh.knowledge.compilation.user.service.UserService;
import com.wjh.knowledge.compilation.user.vo.client.UserAccountVO;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 仅供 Article 服务通过服务发现调用，不经过公开网关。 */
@RestController
@RequiredArgsConstructor
public class ArticleAudienceController {

    private static final int PAGE_SIZE = 500;

    private final UserAccountMapper userAccountMapper;

    private final UserFollowMapper userFollowMapper;

    private final UserStatsMapper userStatsMapper;

    private final ActivityEventMapper activityEventMapper;

    private final UserService userService;

    @GetMapping("/internal/users/{authorId}/article-author")
    public Map<String, String> articleAuthor(@PathVariable("authorId") long authorId) {
        UserAccount author = userAccountMapper.selectById(authorId);
        if (author == null || !Integer.valueOf(1).equals(author.getAccountStatus())) {
            return Collections.emptyMap();
        }
        Map<String, String> profile = new HashMap<>();
        profile.put("nickname", author.getNickname());
        profile.put("avatarUrl", author.getAvatarUrl());
        return profile;
    }

    @GetMapping("/internal/users/{viewerId}/verified-followees")
    public List<Long> verifiedFollowees(@PathVariable("viewerId") long viewerId) {
        return userFollowMapper.verifiedFollowees(viewerId);
    }

    @GetMapping("/internal/users/{authorId}/article-count")
    public Long getArticleCount(@PathVariable("authorId") long authorId) {
        Long count = userStatsMapper.getArticleCount(authorId);
        if (count == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "作者统计记录不存在");
        }
        return count;
    }

    @PostMapping("/internal/users/{authorId}/article-count/increment")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void incrementArticleCount(@PathVariable("authorId") long authorId) {
        if (userStatsMapper.incrementArticleCount(authorId) != 1) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "作者统计记录不存在");
        }
    }

    @PostMapping("/internal/users/{authorId}/article-count/decrement")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decrementArticleCount(@PathVariable("authorId") long authorId) {
        if (userStatsMapper.decrementArticleCount(authorId) != 1) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "作者统计记录不存在");
        }
    }

    @GetMapping("/internal/users/{authorId}/article-audience")
    public ArticleAudiencePage getAudience(@PathVariable("authorId") long authorId,
                                           @RequestParam("cursor") long cursor) {
        UserAccount author = userAccountMapper.selectById(authorId);
        if (author == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "文章作者不存在");
        }
        ArticleAudiencePage page = new ArticleAudiencePage();
        page.setVerified(Integer.valueOf(1).equals(author.getIsVerified()));
        if (page.getVerified()) {
            page.setFollowers(Collections.emptyList());
            return page;
        }
        List<ArticleAudiencePage.Follower> rows = userFollowMapper.articleAudience(authorId, cursor, PAGE_SIZE + 1);
        if (rows.size() > PAGE_SIZE) {
            page.setNextCursor(rows.get(PAGE_SIZE - 1).getId());
            rows = rows.subList(0, PAGE_SIZE);
        }
        page.setFollowers(rows);
        return page;
    }

    @PostMapping("/internal/users/addActivity")
    public Result<Long> insertActivity (@RequestBody ActivityEvent activityEvent) {
        activityEvent.setIsDeleted(0);
        activityEventMapper.insert(activityEvent);
        return Result.success(activityEvent.getId(), "动态添加成功");
    }

    @DeleteMapping("/internal/users/{userId}/articles/{articleId}/activities/{actionType}")
    public void deleteArticleActivity(@PathVariable("userId") long userId, @PathVariable("articleId") long articleId,
                                      @PathVariable("actionType") int actionType) {
        if (userId <= 0 || articleId <= 0 || (actionType != ActivityTypeEnum.ARTICLE_LIKE.code
                && actionType != ActivityTypeEnum.ARTICLE_COLLECT.code)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "文章动态参数无效");
        }
        activityEventMapper.markDeleted(userId, actionType, ActivityTargetType.ARTICLE.code, articleId);
    }

    @GetMapping("/internal/users/{userId}/info")
    public Result<UserAccountVO> getUserInfo(@PathVariable("userId") Long userId) {
        UserAccount user = userAccountMapper.selectById(userId);
        if (user == null) {
            return Result.error("用户不存在", 404);
        }
        UserAccountVO userAccountVO = new UserAccountVO();
        userAccountVO.setId(user.getId());
        userAccountVO.setNickname(user.getNickname());
        userAccountVO.setAvatarUrl(user.getAvatarUrl());
        return Result.success(userAccountVO, "用户信息获取成功");
    }

    @GetMapping("/internal/users/{userId}/followers")
    public Result<List<Long>> getFollowers(@PathVariable("userId") Long userId) {
        return Result.success(userService.getFollowers(userId), "用户关注列表获取成功");
    }
}
