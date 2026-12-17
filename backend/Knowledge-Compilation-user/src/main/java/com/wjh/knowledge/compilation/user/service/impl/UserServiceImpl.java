package com.wjh.knowledge.compilation.user.service.impl;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.wjh.knowledge.compilation.user.constant.KafkaConstant;
import com.wjh.knowledge.compilation.user.constant.RedisKeyConstant;
import com.wjh.knowledge.compilation.user.context.UserContext;
import com.wjh.knowledge.compilation.user.dto.UpdatePasswordRequestDTO;
import com.wjh.knowledge.compilation.user.dto.UpdateProfileRequestDTO;
import com.wjh.knowledge.compilation.user.dto.UserContextDTO;
import com.wjh.knowledge.compilation.user.entity.UserAccount;
import com.wjh.knowledge.compilation.user.entity.UserFollow;
import com.wjh.knowledge.compilation.user.entity.UserStats;
import com.wjh.knowledge.compilation.user.mapper.UserAccountMapper;
import com.wjh.knowledge.compilation.user.mapper.UserFollowMapper;
import com.wjh.knowledge.compilation.user.mapper.UserStatsMapper;
import com.wjh.knowledge.compilation.user.service.UserService;
import com.wjh.knowledge.compilation.user.vo.CurrentUserVO;
import com.wjh.knowledge.compilation.user.vo.UserToElasticsearchVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * @author wjh
 * @description 用户服务实现类
 */
@Service
@Slf4j
public class UserServiceImpl implements UserService {

    @Autowired
    private UserAccountMapper userAccountMapper;
    @Autowired
    private StringRedisTemplate stringRedisTemplate;
    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;
    @Autowired
    private UserStatsMapper userStatsMapper;
    @Autowired
    private UserFollowMapper userFollowMapper;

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
        userAccount.setUpdatedAt(LocalDateTime.now());
        userAccountMapper.updateById(userAccount);
        log.info("用户修改个人信息成功: {}", updateProfileRequestDTO.getUserId());
        UserStats userStats = userStatsMapper.selectOne(new QueryWrapper<UserStats>().eq("user_id", userAccount.getId()));
        // 发送用户更新消息
        UserToElasticsearchVO userToElasticsearchVO = getUserToElasticsearchVO(userAccount, userStats);
        kafkaTemplate.send(KafkaConstant.USER_UPDATE_TOPIC_NAME, JSON.toJSONString(userToElasticsearchVO));
        // 构建返回对象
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
        userAccount.setUpdatedAt(LocalDateTime.now());
        userAccountMapper.updateById(userAccount);
        stringRedisTemplate.delete(RedisKeyConstant.USER_LOGIN_TOKEN_KEY + token);
    }

    @Override
    public void logout(String token) {
        // 删除用户登录令牌
        stringRedisTemplate.delete(RedisKeyConstant.USER_LOGIN_TOKEN_KEY + token);
    }

    @Override
    public Set<String> getFollowedUser(List<String> targetUserList) {
        List<Long> userIdList = targetUserList.stream().map(Long::valueOf).collect(Collectors.toList());
        Long currentUserId = UserContext.getUserContext().getId();
        List<UserFollow> userFollowList = userFollowMapper.selectList(new QueryWrapper<UserFollow>().eq("followee_id", currentUserId).in("follower_id", userIdList));
        return userFollowList.stream().map(UserFollow::getFollowerId).map(String::valueOf).collect(Collectors.toSet());
    }

    private static UserToElasticsearchVO getUserToElasticsearchVO(UserAccount userAccount, UserStats userStats) {
        UserToElasticsearchVO userToElasticsearchVO = new UserToElasticsearchVO();
        userToElasticsearchVO.setId(userAccount.getId().toString());
        userToElasticsearchVO.setPhone(userAccount.getPhone());
        userToElasticsearchVO.setIsVerified(userAccount.getIsVerified().toString());
        userToElasticsearchVO.setNickname(userAccount.getNickname());
        userToElasticsearchVO.setAvatarUrl(userAccount.getAvatarUrl());
        userToElasticsearchVO.setAccountStatus(userAccount.getAccountStatus().toString());
        userToElasticsearchVO.setFollowerCount(userStats.getFollowerCount().toString());
        userToElasticsearchVO.setArticleCount(userStats.getArticleCount().toString());
        return userToElasticsearchVO;
    }
}
