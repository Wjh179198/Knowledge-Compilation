package com.wjh.knowledge.compilation.user.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.wjh.knowledge.compilation.user.context.UserContext;
import com.wjh.knowledge.compilation.user.dto.UserContextDTO;
import com.wjh.knowledge.compilation.user.entity.UserAccount;
import com.wjh.knowledge.compilation.user.mapper.UserAccountMapper;
import com.wjh.knowledge.compilation.user.result.Result;
import com.wjh.knowledge.compilation.user.vo.CurrentUserVO;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.Map;

@RestController
@RequestMapping("/knowledge/compilation/user")
public class CurrentUserController {
    private final UserAccountMapper userAccountMapper;

    public CurrentUserController(UserAccountMapper userAccountMapper) {
        this.userAccountMapper = userAccountMapper;
    }

    /**
     * 获取当前用户信息
     * @return 当前用户信息
     */
    @GetMapping("/me")
    public ResponseEntity<Result<Map<String, CurrentUserVO>>> currentUser() {
        UserContextDTO context = UserContext.getUserContext();
        if (context == null) {
            return unauthorized();
        }

        UserAccount account = userAccountMapper.selectOne(new LambdaQueryWrapper<UserAccount>()
                .select(UserAccount::getId, UserAccount::getNickname, UserAccount::getAvatarUrl,
                        UserAccount::getBio, UserAccount::getIsVerified, UserAccount::getAccountStatus)
                .eq(UserAccount::getId, context.getId()));
        if (account == null || !Integer.valueOf(1).equals(account.getAccountStatus())) {
            return unauthorized();
        }

        CurrentUserVO user = new CurrentUserVO(account.getId().toString(), account.getNickname(),
                account.getAvatarUrl(), account.getBio(), Integer.valueOf(1).equals(account.getIsVerified()));
        return ResponseEntity.ok().header("Cache-Control", "no-store")
                .body(Result.success(Collections.singletonMap("user", user), "查询成功"));
    }

    private ResponseEntity<Result<Map<String, CurrentUserVO>>> unauthorized() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Result.error("登录状态已失效，请重新登录", HttpStatus.UNAUTHORIZED.value()));
    }
}
