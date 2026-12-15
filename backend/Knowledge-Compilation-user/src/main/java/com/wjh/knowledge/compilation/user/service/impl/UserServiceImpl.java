package com.wjh.knowledge.compilation.user.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.wjh.knowledge.compilation.user.constant.RedisKeyConstant;
import com.wjh.knowledge.compilation.user.context.UserContext;
import com.wjh.knowledge.compilation.user.dto.UpdatePasswordRequestDTO;
import com.wjh.knowledge.compilation.user.dto.UpdateProfileRequestDTO;
import com.wjh.knowledge.compilation.user.dto.UserContextDTO;
import com.wjh.knowledge.compilation.user.entity.UserAccount;
import com.wjh.knowledge.compilation.user.mapper.UserAccountMapper;
import com.wjh.knowledge.compilation.user.vo.CurrentUserVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * @author wjh
 * @description 用户服务实现类
 */
@Service
@Slf4j
public class UserServiceImpl implements UserService{

    @Autowired
    private UserAccountMapper userAccountMapper;
    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Override
    public CurrentUserVO updateProfile(UpdateProfileRequestDTO updateProfileRequestDTO) {
        UserContextDTO userContext = UserContext.getUserContext();
        UserAccount userAccount = userAccountMapper.selectOne(new QueryWrapper<UserAccount>().eq("id", Long.valueOf(updateProfileRequestDTO.getUserId())));
        if (userAccount == null) {
            log.warn("用户修改个人信息时, 用户不存在: {}", updateProfileRequestDTO.getUserId());
            throw new RuntimeException("用户不存在");
        }
        if (!userContext.getId().equals(Long.valueOf(updateProfileRequestDTO.getUserId()))) {
            log.warn("UserContext id not match with updateProfileRequestDTO userId");
            throw new RuntimeException("没有权限修改其他用户信息");
        }
        userAccount.setNickname(updateProfileRequestDTO.getNickname());
        userAccount.setAvatarUrl(updateProfileRequestDTO.getAvatarUrl());
        userAccount.setBio(updateProfileRequestDTO.getBio());
        userAccountMapper.updateById(userAccount);
        log.info("用户修改个人信息成功: {}", updateProfileRequestDTO.getUserId());
        return new CurrentUserVO(userAccount.getId().toString(), userAccount.getNickname(), userAccount.getAvatarUrl(), userAccount.getBio(), Integer.valueOf(1).equals(userAccount.getIsVerified()));
    }

    @Override
    public void updatePassword(UpdatePasswordRequestDTO updatePasswordRequestDTO, String token) {
        UserContextDTO userContext = UserContext.getUserContext();
        Long userId = userContext.getId();
        UserAccount userAccount = userAccountMapper.selectOne(new QueryWrapper<UserAccount>().eq("id", userId));
        BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
        if (!passwordEncoder.matches(updatePasswordRequestDTO.getOldPassword(), userAccount.getPasswordHash())) {
            log.warn("用户修改密码时, 旧密码不匹配 userId: {}", userId);
            throw new RuntimeException("旧密码错误");
        }
        userAccount.setPasswordHash(passwordEncoder.encode(updatePasswordRequestDTO.getNewPassword()));
        userAccountMapper.updateById(userAccount);
        stringRedisTemplate.delete(RedisKeyConstant.USER_LOGIN_TOKEN_KEY + token);
    }

    @Override
    public void logout(String token) {
        stringRedisTemplate.delete(RedisKeyConstant.USER_LOGIN_TOKEN_KEY + token);
    }
}
