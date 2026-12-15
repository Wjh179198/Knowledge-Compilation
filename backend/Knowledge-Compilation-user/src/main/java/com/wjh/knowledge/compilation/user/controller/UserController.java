package com.wjh.knowledge.compilation.user.controller;

import com.wjh.knowledge.compilation.user.dto.UpdateProfileRequestDTO;
import com.wjh.knowledge.compilation.user.result.Result;
import com.wjh.knowledge.compilation.user.service.impl.UserService;
import com.wjh.knowledge.compilation.user.vo.CurrentUserVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.Map;

@RestController
@RequestMapping("knowledge/compilation/user")
public class UserController {

    @Autowired
    private UserService userService;

    @PutMapping("/me/profile")
    public Result<Map<String, CurrentUserVO>> updateProfile (@RequestBody UpdateProfileRequestDTO updateProfileRequestDTO) {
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
}
