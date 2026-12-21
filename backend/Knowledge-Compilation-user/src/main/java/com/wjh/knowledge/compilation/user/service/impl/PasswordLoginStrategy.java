package com.wjh.knowledge.compilation.user.service.impl;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.wjh.knowledge.compilation.user.constant.RedisKeyConstant;
import com.wjh.knowledge.compilation.user.dto.LoginRequestDTO;
import com.wjh.knowledge.compilation.user.dto.UserContextDTO;
import com.wjh.knowledge.compilation.user.entity.UserAccount;
import com.wjh.knowledge.compilation.user.mapper.UserAccountMapper;
import com.wjh.knowledge.compilation.user.service.LoginStrategy;
import com.wjh.knowledge.compilation.user.utils.PhoneUtil;
import com.wjh.knowledge.compilation.user.vo.LoginResponseVO;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.StringUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * @author wjh
 * @description 密码登录策略
 * @date 2026/12/15
 */
@Service
@Slf4j
public class PasswordLoginStrategy implements LoginStrategy {

    @Autowired
    private UserAccountMapper userAccountMapper;
    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Override
    public LoginResponseVO login(LoginRequestDTO loginRequestDTO) {
        String phone = loginRequestDTO.getPhone();
        String password = loginRequestDTO.getPassword();
        if (StringUtils.isBlank(phone)) {
            log.warn("用户登录, 缺少手机号");
            throw new RuntimeException("登录失败, 缺少手机号");
        }
        if (!PhoneUtil.isValidPhone(phone)) {
            log.warn("手机号为{}的用户登录, 手机号格式不正确", phone);
            throw new RuntimeException("登录失败, 手机号格式不正确");
        }
        if (StringUtils.isBlank(password)) {
            log.warn("用户登录, 缺少密码");
            throw new RuntimeException("登录失败, 缺少密码");
        }
        UserAccount userAccount = userAccountMapper.selectOne(new QueryWrapper<UserAccount>().eq("phone", phone));
        if (userAccount == null) {
            log.warn("手机号为{}的用户登录, 用户不存在", phone);
            throw new RuntimeException("登录失败, 用户不存在, 请先注册");
        }
        String count = stringRedisTemplate.opsForValue().get(RedisKeyConstant.USER_LOGIN_ERROR_PASSWORD_KEY + phone);
        if (count != null && Integer.parseInt(count) >= RedisKeyConstant.USER_LOGIN_ERROR_PASSWORD_MAX_COUNT) {
            log.warn("手机号为{}的用户登录, 密码错误次数超过限制", phone);
            throw new RuntimeException("登录失败, 密码错误次数超过限制, 请5分钟后再试");
        }
        BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
        if (!passwordEncoder.matches(password, userAccount.getPasswordHash())) {
            log.warn("手机号为{}的用户登录, 密码错误", phone);
            stringRedisTemplate.opsForValue().increment(RedisKeyConstant.USER_LOGIN_ERROR_PASSWORD_KEY + phone, 1L);
            stringRedisTemplate.expire(RedisKeyConstant.USER_LOGIN_ERROR_PASSWORD_KEY + phone, RedisKeyConstant.USER_LOGIN_ERROR_PASSWORD_EXPIRE, TimeUnit.MINUTES);
            throw new RuntimeException("登录失败, 密码错误");
        }
        String token = UUID.randomUUID().toString().substring(0, 16);
        try {
            UserContextDTO userContextDTO = new UserContextDTO();
            BeanUtils.copyProperties(userAccount, userContextDTO);
            userContextDTO.setIsVerified(Integer.valueOf(1).equals(userAccount.getIsVerified()));
            stringRedisTemplate.opsForValue().set(RedisKeyConstant.USER_LOGIN_TOKEN_KEY + token, JSON.toJSONString(userContextDTO), RedisKeyConstant.USER_LOGIN_TOKEN_EXPIRE, TimeUnit.MINUTES);
        } catch (Exception e) {
            log.error("用户登录, 生成token失败", e);
            throw new RuntimeException("服务器繁忙, 请稍后再试");
        }
        stringRedisTemplate.delete(RedisKeyConstant.USER_LOGIN_ERROR_PASSWORD_KEY + phone); // 删除密码错误次数
        return LoginResponseVO.builder()
                .token(token)
                .user(LoginResponseVO.User.builder().id(userAccount.getId()).nickname(userAccount.getNickname()).build())
                .build();
    }

    @Override
    public String getLoginType() {
        return "PASSWORD";
    }
}
