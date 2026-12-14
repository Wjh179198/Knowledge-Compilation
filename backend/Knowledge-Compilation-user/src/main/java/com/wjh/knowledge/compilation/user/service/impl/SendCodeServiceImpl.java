package com.wjh.knowledge.compilation.user.service.impl;

import com.wjh.knowledge.compilation.user.constant.RedisKeyConstant;
import com.wjh.knowledge.compilation.user.exception.LimitException;
import com.wjh.knowledge.compilation.user.service.SendCodeService;
import com.wjh.knowledge.compilation.user.utils.PhoneUtil;
import com.wjh.knowledge.compilation.user.utils.RedisLimitUtil;
import com.wjh.knowledge.compilation.user.utils.SendCodeUtil;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

/**
 * @author wjh
 * @description 发送验证码服务实现类
 * @date 2026/12/14
 */
@Service
@Slf4j
public class SendCodeServiceImpl implements SendCodeService {

    @Autowired
    private StringRedisTemplate stringRedisTemplate;
    @Autowired
    private RedisLimitUtil redisLimitUtil;
    @Autowired
    private SendCodeUtil sendCodeUtil;

    private static final Long SEND_CODE_IS_LIMITED = 0L;

    @Override
    public void sendCode(String phone) {
        if (StringUtils.isBlank(phone)) {
            log.warn("发送短信验证码, 手机号为空");
            throw new RuntimeException("手机号为空, 请稍后再试");
        }
        if (!PhoneUtil.isValidPhone(phone)) {
            log.warn("发送短信验证码, 手机号格式不正确");
            throw new RuntimeException("手机号格式不正确, 请填写正确的手机号");
        }
        if (redisLimitUtil.checkIsLimit(RedisKeyConstant.USER_SEND_CODE_LIMIT_KEY + phone, RedisKeyConstant.USER_SEND_CODE_LIMIT_COUNT, RedisKeyConstant.USER_SEND_CODE_LIMIT_WINDOW).equals(SEND_CODE_IS_LIMITED)) {
            log.warn("手机号为{}的用户发送短信验证码频率过高", phone);
            throw new LimitException("发送短信验证码频率过高, 请稍后再试");
        }
        log.info("手机号为{}的用户发送短信验证码", phone);
        String code = createCode();
        stringRedisTemplate.opsForValue().set(RedisKeyConstant.USER_CODE_KEY + phone, code, RedisKeyConstant.USER_CODE_EXPIRE, TimeUnit.MINUTES);
        try {
            sendCodeUtil.sendCode(phone, code);
        } catch (Exception e) {
            log.error("手机号为{}的用户发送短信验证码失败", phone, e);
            stringRedisTemplate.delete(RedisKeyConstant.USER_CODE_KEY + phone);
            throw new RuntimeException("发送短信验证码失败, 请稍后再试");
        }
        log.info("手机号为{}的用户发送短信验证码成功, 验证码: {}", phone, code);
    }

    public static String createCode() {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            code.append((int) (Math.random() * 10));
        }
        return code.toString();
    }
}
