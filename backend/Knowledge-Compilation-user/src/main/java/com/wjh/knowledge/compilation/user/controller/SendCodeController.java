package com.wjh.knowledge.compilation.user.controller;

import com.wjh.knowledge.compilation.user.exception.LimitException;
import com.wjh.knowledge.compilation.user.result.Result;
import com.wjh.knowledge.compilation.user.service.SendCodeService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 发送验证码控制器类
 */
@RestController
@RequestMapping("knowledge/compilation/user")
public class SendCodeController {

    @Autowired
    private SendCodeService sendCodeService;

    /**
     * 发送验证码
     * @param phone 手机号
     * @return 结果
     */
    @PostMapping("sendCode")
    public Result<String> sendCode(@RequestParam String phone) {
        try {
            sendCodeService.sendCode(phone);
        } catch (LimitException e) {
            return Result.error(e.getMessage(), 429);
        } catch (RuntimeException e) {
            return Result.error(e.getMessage());
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试");
        }
        return Result.success("验证码已发送");
    }
}
