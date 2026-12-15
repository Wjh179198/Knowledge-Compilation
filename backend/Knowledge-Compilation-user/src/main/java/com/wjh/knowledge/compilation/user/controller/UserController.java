package com.wjh.knowledge.compilation.user.controller;

import com.wjh.knowledge.compilation.user.context.UserContext;
import com.wjh.knowledge.compilation.user.dto.UpdatePasswordRequestDTO;
import com.wjh.knowledge.compilation.user.dto.UpdateProfileRequestDTO;
import com.wjh.knowledge.compilation.user.result.Result;
import com.wjh.knowledge.compilation.user.service.impl.UserService;
import com.wjh.knowledge.compilation.user.vo.CurrentUserVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Collections;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@RestController
@RequestMapping("knowledge/compilation/user")
public class UserController {

    private static final Pattern BEARER_TOKEN =
            Pattern.compile("Bearer +([A-Za-z0-9._~+/-]+=*)", Pattern.CASE_INSENSITIVE);

    @Autowired
    private UserService userService;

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
}
