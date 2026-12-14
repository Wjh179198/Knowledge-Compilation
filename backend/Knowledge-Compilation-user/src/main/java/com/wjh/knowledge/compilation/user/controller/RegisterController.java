package com.wjh.knowledge.compilation.user.controller;

import com.wjh.knowledge.compilation.user.dto.RegisterRequestDTO;
import com.wjh.knowledge.compilation.user.result.Result;
import com.wjh.knowledge.compilation.user.service.RegisterService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/knowledge/compilation/user")
public class RegisterController {

    @Autowired
    private RegisterService registerService;

    @PostMapping("/register")
    public Result<String> register(@RequestBody RegisterRequestDTO registerRequestDTO) {
        try {
            registerService.register(registerRequestDTO);
        } catch (Exception e) {
            return Result.error(e.getMessage());
        }
        return Result.success("用户注册成功");
    }
}
