package com.wjh.knowledge.compilation.user.controller;

import com.wjh.knowledge.compilation.user.dto.LoginRequestDTO;
import com.wjh.knowledge.compilation.user.result.Result;
import com.wjh.knowledge.compilation.user.service.LoginStrategy;
import com.wjh.knowledge.compilation.user.utils.LoginStrategyFactory;
import com.wjh.knowledge.compilation.user.vo.LoginResponseVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/knowledge/compilation/user")
public class LoginController {

    @Autowired
    private LoginStrategyFactory loginStrategyFactory;

    /**
     * 登录
     * @param loginRequestDTO 登录请求参数
     * @return 登录响应参数
     */
    @PostMapping("/login")
    public Result<LoginResponseVO> login(@RequestBody LoginRequestDTO loginRequestDTO) {
        LoginStrategy loginStrategy = loginStrategyFactory.getLoginStrategy(loginRequestDTO.getLoginType());
        if (loginStrategy == null) {
            return Result.error("登录类型错误", 400);
        }
        LoginResponseVO responseVO;
        try {
            responseVO = loginStrategy.login(loginRequestDTO);
        } catch (RuntimeException e) {
            return Result.error(e.getMessage(), 400);
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试", 500);
        }
        return Result.success(responseVO, "登录成功");
    }

}
