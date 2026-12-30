package com.wjh.knowledge.compilation.user.controller;

import com.wjh.knowledge.compilation.user.context.UserContext;
import com.wjh.knowledge.compilation.user.dto.UpdatePasswordRequestDTO;
import com.wjh.knowledge.compilation.user.dto.UpdateProfileRequestDTO;
import com.wjh.knowledge.compilation.user.exception.SearchException;
import com.wjh.knowledge.compilation.user.result.Result;
import com.wjh.knowledge.compilation.user.service.NotificationStreamService;
import com.wjh.knowledge.compilation.user.service.UserService;
import com.wjh.knowledge.compilation.user.vo.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@RestController
@RequestMapping("knowledge/compilation/user")
@Slf4j
public class UserController {

    private static final Pattern BEARER_TOKEN = Pattern.compile("Bearer +([A-Za-z0-9._~+/-]+=*)", Pattern.CASE_INSENSITIVE);

    @Autowired
    private UserService userService;

    @Autowired
    private NotificationStreamService notificationStreams;

    @GetMapping(value = "/notifications/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> notificationStream(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        Matcher token = BEARER_TOKEN.matcher(authorization == null ? "" : authorization);
        if (UserContext.getUserContext() == null || !token.matches()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        Long userId = UserContext.getUserContext().getId();
        SseEmitter emitter = notificationStreams.connect(userId, token.group(1));
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_EVENT_STREAM)
                .header(HttpHeaders.CACHE_CONTROL, "no-cache, no-store")
                .header("X-Accel-Buffering", "no")
                .body(emitter);
    }

    /**
     * 修改个人信息
     * @param updateProfileRequestDTO 更新个人信息请求参数
     * @return 修改后的个人信息
     */
    @PutMapping("/me/profile")
    public Result<Map<String, CurrentUserVO>> updateProfile (@RequestBody UpdateProfileRequestDTO updateProfileRequestDTO) {
        if (UserContext.getUserContext() == null) {
            return Result.error("登录状态已失效，请重新登录", HttpStatus.UNAUTHORIZED.value());
        }
        CurrentUserVO currentUserVO;
        try {
            currentUserVO = userService.updateProfile(updateProfileRequestDTO);
        } catch (RuntimeException e) {
            return Result.error(e.getMessage(), 400);
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试", 500);
        }
        return Result.success(Collections.singletonMap("user", currentUserVO), "修改个人信息成功");
    }

    /**
     * 修改密码
     * @param updatePasswordRequestDTO 更新密码请求参数
     * @param authorization 登录令牌
     * @return 修改密码结果
     */
    @PutMapping("/me/password")
    public Result<String> updatePassword (@RequestBody UpdatePasswordRequestDTO updatePasswordRequestDTO, @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        Matcher token = BEARER_TOKEN.matcher(authorization == null ? "" : authorization);
        if (UserContext.getUserContext() == null || !token.matches()) {
            return Result.error("登录状态已失效，请重新登录", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            userService.updatePassword(updatePasswordRequestDTO, token.group(1));
        } catch (RuntimeException e) {
            return Result.error(e.getMessage(), 400);
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试", 500);
        }
        return Result.success("修改密码成功");
    }

    /**
     * 退出登录
     * @param authorization 登录令牌
     * @return 退出登录结果
     */
    @PostMapping("/logout")
    public ResponseEntity<Result<String>> logout(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        Matcher token = BEARER_TOKEN.matcher(authorization == null ? "" : authorization);
        if (UserContext.getUserContext() == null || !token.matches()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                    .body(Result.error("登录状态已失效，请重新登录", 401));
        }
        try {
            userService.logout(token.group(1));
            return ResponseEntity.ok(Result.success("退出登录成功"));
        } catch (DataAccessException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Result.error("认证服务暂时不可用，请稍后重试", 503));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Result.error("服务器繁忙，请稍后重试", 500));
        }
    }

    /**
     * 根据关键字搜索用户
     * @param keyword 关键字
     * @param page 页码
     * @param size 每页大小
     * @return 搜索结果
     */
    @PostMapping("/search")
    public Result<UserSearchVO> searchUsers(@RequestParam String keyword, @RequestParam Integer page,
                                            @RequestParam Integer size) {
        if (UserContext.getUserContext() == null) {
            return Result.error("登录状态已失效，请重新登录", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            return Result.success(userService.searchUser(keyword, page, size), "搜索成功");
        } catch (SearchException | IllegalArgumentException e) {
            return Result.error(e.getMessage());
        } catch (RuntimeException e) {
            log.error("用户搜索处理失败, page: {}, size: {}", page, size, e);
            return Result.error("服务器繁忙，请稍后重试");
        }
    }

    @PostMapping("/follow/check/isFollowed")
    public Result<Set<String>> checkIsFollowed(@RequestBody List<String> targetUserList) {
        if (UserContext.getUserContext() == null) {
            return Result.error("登录状态已失效，请重新登录", HttpStatus.UNAUTHORIZED.value());
        }
        Set<String> followedUserList = userService.getFollowedUser(targetUserList);
        return Result.success(followedUserList, "查询成功");
    }

    /**
     * 关注用户
     * @param userId 用户ID
     * @return 关注结果
     */
    @PutMapping("/{userId}/follow")
    public Result<FollowResponseVO> follow(@PathVariable Long userId) {
        return changeFollow(userId, true);
    }

    /**
     * 取关用户
     * @param userId 用户ID
     * @return 取关结果
     */
    @DeleteMapping("/{userId}/follow")
    public Result<FollowResponseVO> unfollow(@PathVariable Long userId) {
        return changeFollow(userId, false);
    }

    private Result<FollowResponseVO> changeFollow(Long userId, boolean following) {
        if (UserContext.getUserContext() == null) {
            return Result.error("登录状态已失效，请重新登录", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            return following ? Result.success(userService.follow(userId), "关注成功")
                    : Result.success(userService.unfollow(userId), "取关成功");
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage(), HttpStatus.BAD_REQUEST.value());
        }
    }

    @PostMapping("/follow/check/relationships")
    public Result<Map<String, String>> followRelationships(@RequestBody List<String> targetUserList) {
        if (UserContext.getUserContext() == null) {
            return Result.error("登录状态已失效，请重新登录", HttpStatus.UNAUTHORIZED.value());
        }
        if (targetUserList.size() > 50) {
            return Result.error("一次最多查询 50 个用户", HttpStatus.BAD_REQUEST.value());
        }
        return Result.success(userService.getFollowRelationships(targetUserList), "查询成功");
    }

    /**
     * 获取用户主页
     * @param userId 用户ID
     * @return 用户主页信息
     */
    @GetMapping("/{userId}/home")
    public Result<UserHomeVO> getUserHome(@PathVariable Long userId) {
        if (UserContext.getUserContext() == null) {
            return Result.error("登录状态已失效，请重新登录", HttpStatus.UNAUTHORIZED.value());
        }
        return Result.success(userService.getUserHome(userId), "查询成功");
    }

    /**
     * 获取关注列表
     * @param userId 用户ID
     * @param cursor 游标
     * @param size 大小
     * @return 关注列表
     */
    @GetMapping("/{userId}/following")
    public Result<UserSearchFollowVO> getFollowing (@PathVariable Long userId, @RequestParam(required = false) Long cursor, @RequestParam Integer size) {
        if (UserContext.getUserContext() == null) {
            return Result.error("登录状态已失效，请重新登录", HttpStatus.UNAUTHORIZED.value());
        }
        return Result.success(userService.getFollowing(userId, cursor, size), "查询成功");
    }

    /**
     * 获取粉丝列表
     * @param userId 用户ID
     * @param cursor 游标
     * @param size 大小
     * @return 粉丝列表
     */
    @GetMapping("/{userId}/followers")
    public Result<UserSearchFollowVO> getFollowers (@PathVariable Long userId, @RequestParam(required = false) Long cursor, @RequestParam Integer size) {
        if (UserContext.getUserContext() == null) {
            return Result.error("登录状态已失效，请重新登录", HttpStatus.UNAUTHORIZED.value());
        }
        return Result.success(userService.getFollowers(userId, cursor, size), "查询成功");
    }

    /**
     * 获取用户动态
     * @param userId 用户ID
     * @param cursor 游标
     * @param size 大小
     * @return 用户动态列表
     */
    @GetMapping("/{userId}/activities")
    public Result<UserActivityVO> getUserActivities(@PathVariable Long userId, @RequestParam(required = false) Long cursor, @RequestParam Integer size) {
        if (UserContext.getUserContext() == null) {
            return Result.error("登录状态已失效，请重新登录", HttpStatus.UNAUTHORIZED.value());
        }
        return Result.success(userService.getUserActivities(userId, cursor, size), "查询成功");
    }

    /**
     * 获取通知列表
     * @param size 大小
     * @param cursor 游标
     * @return 通知列表
     */
    @GetMapping("/notifications")
    public Result<NotificationFeedVO> getNotifications(@RequestParam(value = "size", defaultValue = "20") Integer size,
                                                      @RequestParam(value = "cursor", required = false) String cursor) {
        if (UserContext.getUserContext() == null) {
            return Result.error("登录状态已失效，请重新登录", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            NotificationFeedVO notifications = userService.getNotifications(size, cursor);
            return Result.success(notifications, "查询成功");
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage(), HttpStatus.BAD_REQUEST.value());
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR.value());
        }
    }

    /**
     * 获取通知未读数量
     * @return 未读通知数量
     */
    @GetMapping("/notifications/unread-count")
    public Result<Map<String, Long>> getNotificationsUnreadCount() {
        if (UserContext.getUserContext() == null) {
            return Result.error("登录状态已失效，请重新登录", HttpStatus.UNAUTHORIZED.value());
        }
        return Result.success(userService.getNotificationsUnreadCount(), "查询成功");
    }

    @PutMapping("/notifications/{notificationId}/read")
    public Result<Map<String, Long>> readNotification(@PathVariable("notificationId") Long notificationId) {
        if (UserContext.getUserContext() == null) {
            return Result.error("登录状态已失效，请重新登录", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            return Result.success(userService.readNotification(notificationId), "标记成功");
        } catch (NoSuchElementException e) {
            return Result.error("通知不存在", HttpStatus.NOT_FOUND.value());
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage(), HttpStatus.BAD_REQUEST.value());
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR.value());
        }
    }

    @PutMapping("/notifications/read-all")
    public Result<Map<String, Long>> readAllNotifications() {
        if (UserContext.getUserContext() == null) {
            return Result.error("登录状态已失效，请重新登录", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            return Result.success(userService.readAllNotifications(), "标记成功");
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR.value());
        }
    }

    @GetMapping("/mutual-follows")
    public Result<UserMutualVO> getMutualFollows (@RequestParam Integer size, @RequestParam(required = false) String cursor) {
        if (UserContext.getUserContext() == null) {
            return Result.error("登录状态已失效，请重新登录", HttpStatus.UNAUTHORIZED.value());
        }
        return Result.success(userService.getMutualFollows(size, cursor), "查询成功");
    }

}
