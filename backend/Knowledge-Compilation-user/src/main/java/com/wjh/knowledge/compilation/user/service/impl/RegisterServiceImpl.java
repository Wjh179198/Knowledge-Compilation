package com.wjh.knowledge.compilation.user.service.impl;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.wjh.knowledge.compilation.user.constant.KafkaConstant;
import com.wjh.knowledge.compilation.user.constant.RedisKeyConstant;
import com.wjh.knowledge.compilation.user.dto.RegisterRequestDTO;
import com.wjh.knowledge.compilation.user.entity.UserAccount;
import com.wjh.knowledge.compilation.user.entity.UserStats;
import com.wjh.knowledge.compilation.user.mapper.UserAccountMapper;
import com.wjh.knowledge.compilation.user.mapper.UserStatsMapper;
import com.wjh.knowledge.compilation.user.service.RegisterService;
import com.wjh.knowledge.compilation.user.utils.PhoneUtil;
import com.wjh.knowledge.compilation.user.vo.kafka.UserToElasticsearchVO;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * @author wjh
 * @description 用户注册服务实现类
 * @date 2026/12/14
 */
@Service
@Slf4j
public class RegisterServiceImpl implements RegisterService {

    private static final String USER_DEFAULT_AVATAR_URL = "https://i1.hdslb.com/bfs/face/341180376c44380a6cafe89bb15de387d5945505.jpg";

    @Autowired
    private UserAccountMapper userAccountMapper;
    @Autowired
    private UserStatsMapper userStatsMapper;
    @Autowired
    private StringRedisTemplate stringRedisTemplate;
    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void register(RegisterRequestDTO registerRequestDTO) {
        boolean isAvailable = StringUtils.isNotBlank(registerRequestDTO.getPhone())
                && StringUtils.isNotBlank(registerRequestDTO.getPassword())
                && StringUtils.isNotBlank(registerRequestDTO.getCode());
        if (!isAvailable) {
            throw new RuntimeException("参数不能为空");
        }
        if (!PhoneUtil.isValidPhone(registerRequestDTO.getPhone())) {
            throw new RuntimeException("手机号格式不正确, 请填写正确的手机号");
        }
        log.info("开始注册用户, phone: {}, password: {}, code: {}", registerRequestDTO.getPhone(), registerRequestDTO.getPassword(), registerRequestDTO.getCode());
        int count = userAccountMapper.selectCount(new QueryWrapper<UserAccount>().eq("phone", registerRequestDTO.getPhone()));
        if (count > 0) {
            log.warn("用户注册: 该手机号已存在, phone: {}", registerRequestDTO.getPhone());
            throw new RuntimeException("该手机号已存在");
        }
        // 验证码校验
        String code = stringRedisTemplate.opsForValue().get(RedisKeyConstant.USER_CODE_KEY + registerRequestDTO.getPhone());
        if (!registerRequestDTO.getCode().equals(code)) {
            log.warn("用户注册: 验证码错误, phone: {}", registerRequestDTO.getPhone());
            throw new RuntimeException("验证码错误");
        }
        // 删除验证码
        stringRedisTemplate.delete(RedisKeyConstant.USER_CODE_KEY + registerRequestDTO.getPhone());
        log.info("用户注册: 验证码已删除, phone: {}", registerRequestDTO.getPhone());
        // 添加用户
        UserAccount userAccount = new UserAccount();
        userAccount.setPhone(registerRequestDTO.getPhone());
        BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
        userAccount.setPasswordHash(passwordEncoder.encode(registerRequestDTO.getPassword()));
        userAccount.setNickname(UUID.randomUUID().toString().substring(0, 8));
        userAccount.setAvatarUrl(USER_DEFAULT_AVATAR_URL);
        userAccountMapper.insert(userAccount);
        // 添加用户额外信息
        UserStats userStats = new UserStats();
        userStats.setUserId(userAccount.getId());
        userStatsMapper.insert(userStats);
        log.info("用户注册: 用户已添加, userId: {}", userAccount.getId());
        log.info("用户注册: 用户额外信息已添加, userId: {}", userAccount.getId());
        // 发送注册成功消息
        log.info("用户注册: 发送注册成功消息, userId: {}", userAccount.getId());
        UserToElasticsearchVO userToElasticsearchVO = getUserToElasticsearchVO(userAccount);
        kafkaTemplate.send(KafkaConstant.USER_REGISTER_TOPIC_NAME, JSON.toJSONString(userToElasticsearchVO));
    }

    private static UserToElasticsearchVO getUserToElasticsearchVO(UserAccount userAccount) {
        UserToElasticsearchVO userToElasticsearchVO = new UserToElasticsearchVO();
        userToElasticsearchVO.setId(String.valueOf(userAccount.getId()));
        userToElasticsearchVO.setPhone(userAccount.getPhone());
        userToElasticsearchVO.setNickname(userAccount.getNickname());
        userToElasticsearchVO.setIsVerified("0");
        userToElasticsearchVO.setAvatarUrl(userAccount.getAvatarUrl());
        userToElasticsearchVO.setFollowerCount("0");
        userToElasticsearchVO.setAccountStatus("1");
        userToElasticsearchVO.setArticleCount("0");
        return userToElasticsearchVO;
    }
}
