package com.wjh.knowledge.compilation.user.service.impl;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.wjh.knowledge.compilation.user.constant.ElasticsearchConstant;
import com.wjh.knowledge.compilation.user.constant.KafkaConstant;
import com.wjh.knowledge.compilation.user.constant.RedisKeyConstant;
import com.wjh.knowledge.compilation.user.context.UserContext;
import com.wjh.knowledge.compilation.user.dto.UpdatePasswordRequestDTO;
import com.wjh.knowledge.compilation.user.dto.UpdateProfileRequestDTO;
import com.wjh.knowledge.compilation.user.dto.UserContextDTO;
import com.wjh.knowledge.compilation.user.entity.*;
import com.wjh.knowledge.compilation.user.enums.ActivityTargetType;
import com.wjh.knowledge.compilation.user.enums.ActivityTypeEnum;
import com.wjh.knowledge.compilation.user.exception.SearchException;
import com.wjh.knowledge.compilation.user.mapper.*;
import com.wjh.knowledge.compilation.user.service.UserService;
import com.wjh.knowledge.compilation.user.vo.*;
import com.wjh.knowledge.compilation.user.vo.kafka.UserFollowVO;
import com.wjh.knowledge.compilation.user.vo.kafka.UserToElasticsearchVO;
import lombok.extern.slf4j.Slf4j;
import org.elasticsearch.action.search.SearchRequest;
import org.elasticsearch.action.search.SearchResponse;
import org.elasticsearch.action.update.UpdateRequest;
import org.elasticsearch.client.RequestOptions;
import org.elasticsearch.client.RestHighLevelClient;
import org.elasticsearch.common.lucene.search.function.CombineFunction;
import org.elasticsearch.common.lucene.search.function.FieldValueFactorFunction;
import org.elasticsearch.common.lucene.search.function.FunctionScoreQuery;
import org.elasticsearch.index.query.BoolQueryBuilder;
import org.elasticsearch.index.query.QueryBuilders;
import org.elasticsearch.index.query.functionscore.FunctionScoreQueryBuilder;
import org.elasticsearch.index.query.functionscore.ScoreFunctionBuilders;
import org.elasticsearch.script.Script;
import org.elasticsearch.script.ScriptType;
import org.elasticsearch.search.SearchHit;
import org.elasticsearch.search.SearchHits;
import org.elasticsearch.search.builder.SearchSourceBuilder;
import org.elasticsearch.search.fetch.subphase.highlight.HighlightBuilder;
import org.elasticsearch.search.sort.SortOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationAdapter;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.stream.Collectors;

/**
 * @author wjh
 * @description 用户服务实现类
 */
@Service
@Slf4j
public class UserServiceImpl implements UserService {

    private static final int MAX_PAGE_SIZE = 50;

    private static final int MAX_SEARCH_RESULTS = 10_000;

    private static final float FOLLOWER_SCORE_WEIGHT = 0.05f;

    private static final float ARTICLE_SCORE_WEIGHT = 0.08f;

    private static final float MAX_ACTIVITY_BOOST = 1.0f;

    private static final DefaultRedisScript<Long> USER_FOLLOW_SCRIPT;

    private static final DefaultRedisScript<Long> USER_UNFOLLOW_SCRIPT;

    static {
        USER_FOLLOW_SCRIPT = new DefaultRedisScript<>();
        USER_FOLLOW_SCRIPT.setLocation(new ClassPathResource("user_follow.lua"));
        USER_FOLLOW_SCRIPT.setResultType(Long.class);

        USER_UNFOLLOW_SCRIPT = new DefaultRedisScript<>();
        USER_UNFOLLOW_SCRIPT.setLocation(new ClassPathResource("user_unfollow.lua"));
        USER_UNFOLLOW_SCRIPT.setResultType(Long.class);
    }

    @Autowired
    private UserAccountMapper userAccountMapper;
    @Autowired
    private StringRedisTemplate stringRedisTemplate;
    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;
    @Autowired
    private ApplicationEventPublisher eventPublisher;
    @Autowired
    private UserStatsMapper userStatsMapper;
    @Autowired
    private UserFollowMapper userFollowMapper;
    @Autowired
    private UserFollowEventMapper userFollowEventMapper;
    @Autowired
    private RestHighLevelClient restHighLevelClient;
    @Autowired
    private ActivityEventMapper activityEventMapper;
    @Autowired
    private ThreadPoolExecutor threadPoolExecutor;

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
        if (targetUserList.isEmpty()) {
            return Collections.emptySet();
        }
        List<Long> userIdList = targetUserList.stream().map(Long::valueOf).collect(Collectors.toList());
        Long currentUserId = UserContext.getUserContext().getId();
        List<UserFollow> userFollowList = userFollowMapper.selectList(new QueryWrapper<UserFollow>().eq("followee_id", currentUserId).in("follower_id", userIdList));
        return userFollowList.stream().map(UserFollow::getFollowerId).map(String::valueOf).collect(Collectors.toSet());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public FollowResponseVO follow(Long userId) {
        UserContextDTO currentUser = UserContext.getUserContext();
        if (currentUser.getId().equals(userId)) {
            log.warn("用户不能关注自己: {}", userId);
            throw new RuntimeException("用户不能关注自己");
        }
        UserAccount userAccount = userAccountMapper.selectOne(new QueryWrapper<UserAccount>().eq("id", userId));
        if (userAccount == null) {
            log.warn("用户关注时, 被关注用户不存在: {}", userId);
            throw new RuntimeException("用户不存在");
        }
        String key = RedisKeyConstant.USER_FOLLOW_KEY + currentUser.getId();
        Long executeRes = stringRedisTemplate.execute(USER_FOLLOW_SCRIPT, Collections.singletonList(key), userId.toString());
        if (executeRes == null) {
            throw new IllegalStateException("Redis 关注脚本未返回结果");
        }
        if (executeRes == 0L) {
            log.warn("用户{}关注用户{}失败, 由于重复关注", currentUser.getId(), userId);
            throw new RuntimeException("关注失败, 不能重复关注");
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronizationAdapter() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    stringRedisTemplate.opsForSet().remove(key, userId.toString());
                }
            }
        });
        UserFollow follow = UserFollow.builder().followerId(currentUser.getId()).followeeId(userId)
                .createdAt(LocalDateTime.now()).build();
        userFollowMapper.insert(follow);
        if (userStatsMapper.changeFollowerCount(userId, 1) != 1) {
            throw new IllegalStateException("目标用户统计记录不存在");
        }
        if (userStatsMapper.changeFollowingCount(currentUser.getId(), 1) != 1) {
            throw new IllegalStateException("当前用户统计记录不存在");
        }
        UserStats stats = userStatsMapper.selectById(userId);
        recordFollowEvent(currentUser.getId(), userId, 1);
        boolean mutual = getFollowedUser(Collections.singletonList(userId.toString())).contains(userId.toString());
        return FollowResponseVO.builder().relationship(relationship(true, mutual))
                .followerCount(stats.getFollowerCount()).build();
    }

    private void recordFollowEvent(Long followerId, Long followeeId, int type) {
        UserFollowEvent event = UserFollowEvent.builder().followerId(followerId).followeeId(followeeId)
                .type(type).status(UserFollowEvent.PENDING).createAt(LocalDateTime.now()).build();
        if (userFollowEventMapper.insert(event) != 1 || event.getId() == null) {
            throw new IllegalStateException("关注事件写入失败");
        }
        eventPublisher.publishEvent(UserFollowVO.builder().eventId(event.getId())
                .followerId(followerId.toString()).followeeId(followeeId.toString())
                .type(String.valueOf(type)).followTime(event.getCreateAt()).build());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void sync(UserFollowVO event) throws IOException {
        long followeeId = Long.parseLong(event.getFolloweeId());
        boolean unfollow = "0".equals(event.getType());
        int rows = userFollowEventMapper.update(null, new UpdateWrapper<UserFollowEvent>()
                .eq("id", event.getEventId()).eq("status", UserFollowEvent.PENDING)
                .eq("follower_id", Long.valueOf(event.getFollowerId())).eq("followee_id", followeeId)
                .eq("type", Integer.valueOf(event.getType())).set("status", UserFollowEvent.PROCESSED));
        if (rows == 0) {
            return;
        }
        if (!unfollow) {
            activityEventMapper.insert(ActivityEvent.builder()
                    .actorUserId(Long.valueOf(event.getFollowerId()))
                    .actionType(ActivityTypeEnum.USER_FOLLOW.code)
                    .targetId(followeeId)
                    .targetType(ActivityTargetType.USER.code)
                    .visibility(1)
                    .createdAt(LocalDateTime.now()).build());
        }
        adjustFollowerCount(followeeId, unfollow ? -1L : 1L);
    }

    void adjustFollowerCount(long followeeId, long delta) throws IOException {
        // 兼容旧文档中的字符串 "0" 和浮点数 1.0，写回时保持 long。
        Script adjustCount = new Script(ScriptType.INLINE, "painless",
                "def count = ctx._source.follower_count; " +
                "long value = 0L; " +
                "if (count instanceof Number) { value = ((Number) count).longValue(); } " +
                "else if (count != null) { value = Long.parseLong(count.toString()); } " +
                "long next = value + (long) params.delta; " +
                "ctx._source.follower_count = next < 0L ? 0L : next;",
                Collections.singletonMap("delta", delta));
        UpdateRequest request = new UpdateRequest(ElasticsearchConstant.USER_INDEX_NAME, "_doc", Long.toString(followeeId))
                .script(adjustCount).retryOnConflict(3);
        restHighLevelClient.update(request, RequestOptions.DEFAULT);
    }

    @TransactionalEventListener
    public void sendFollowAfterCommit(UserFollowVO event) {
        kafkaTemplate.send(KafkaConstant.USER_FOLLOW_TOPIC_NAME, event.getFolloweeId(), JSON.toJSONString(event))
                .addCallback(result -> {}, error -> log.error("关注消息发送失败, eventId={}", event.getEventId(), error));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public FollowResponseVO unfollow(Long userId) {
        Long viewerId = UserContext.getUserContext().getId();
        if (viewerId.equals(userId)) {
            throw new IllegalArgumentException("不能取关自己");
        }
        String key = RedisKeyConstant.USER_FOLLOW_KEY + viewerId;
        Long removed = stringRedisTemplate.execute(USER_UNFOLLOW_SCRIPT, Collections.singletonList(key), userId.toString());
        if (removed == null) {
            throw new IllegalStateException("Redis 取关脚本未返回结果");
        }

        if (removed == 1L) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronizationAdapter() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) {
                        stringRedisTemplate.opsForSet().add(key, userId.toString());
                    }
                }
            });
        }

        // Redis 返回 0 也可能是缓存缺失，以 MySQL 锁定的关系决定是否扣减。
        UserFollow follow = userFollowMapper.selectOne(new QueryWrapper<UserFollow>()
                .eq("follower_id", viewerId).eq("followee_id", userId).last("FOR UPDATE"));
        if (follow != null) {
            if (userFollowMapper.deleteById(follow.getId()) != 1
                    || userStatsMapper.changeFollowerCount(userId, -1) != 1
                    || userStatsMapper.changeFollowingCount(viewerId, -1) != 1) {
                throw new IllegalStateException("取关失败，关注关系或用户统计异常");
            }
            recordFollowEvent(viewerId, userId, 0);
        }
        UserStats stats = userStatsMapper.selectById(userId);
        if (stats == null) {
            throw new IllegalArgumentException("用户不存在");
        }
        boolean followsMe = getFollowedUser(Collections.singletonList(userId.toString())).contains(userId.toString());
        return FollowResponseVO.builder().relationship(relationship(false, followsMe))
                .followerCount(stats.getFollowerCount()).build();
    }


    @Override
    public Map<String, String> getFollowRelationships(List<String> targetUserList) {
        if (targetUserList.isEmpty()) {
            return Collections.emptyMap();
        }
        Long viewerId = UserContext.getUserContext().getId();
        List<Long> targetIds = targetUserList.stream().map(Long::valueOf).collect(Collectors.toList());
        Set<String> followers = getFollowedUser(targetUserList);
        Set<String> following = userFollowMapper.selectList(new QueryWrapper<UserFollow>()
                .eq("follower_id", viewerId).in("followee_id", targetIds))
                .stream().map(edge -> edge.getFolloweeId().toString()).collect(Collectors.toSet());
        Map<String, String> relationships = new HashMap<>();
        for (String targetId : targetUserList) {
            relationships.put(targetId, viewerId.toString().equals(targetId) ? "SELF"
                    : relationship(following.contains(targetId), followers.contains(targetId)));
        }
        return relationships;
    }

    @Override
    public UserSearchVO searchUser(String keyword, Integer page, Integer size) {
        keyword = trim(keyword);
        if (keyword.isEmpty() || keyword.length() > 64) {
            log.warn("用户搜索关键字为空或长度超过64");
            throw new IllegalArgumentException("用户搜索关键字为空或长度超过64");
        }
        if (page == null || page < 1) {
            throw new IllegalArgumentException("页码必须从 1 开始");
        }
        if (size == null || size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("每页条数必须在 1 到 " + MAX_PAGE_SIZE + " 之间");
        }
        long offset = (page - 1L) * size;
        if (offset >= MAX_SEARCH_RESULTS) {
            return UserSearchVO.builder()
                    .items(Collections.emptyList())
                    .hasMore(false)
                    .build();
        }
        int from = (int) offset;
        int fetchSize = Math.min(size + 1, MAX_SEARCH_RESULTS - from);

        SearchSourceBuilder sourceBuilder = new SearchSourceBuilder();
        BoolQueryBuilder boolQuery = QueryBuilders.boolQuery();
        boolQuery.should(QueryBuilders.matchQuery("nickname", keyword));
        boolQuery.should(QueryBuilders.wildcardQuery("nickname.keyword", nicknameContainsPattern(keyword)).boost(0.2f));
        boolQuery.minimumShouldMatch(1);
        boolQuery.filter(QueryBuilders.termQuery("account_status", 1));
        sourceBuilder.query(scoreUsers(boolQuery));
        sourceBuilder.sort("_score", SortOrder.DESC);
        sourceBuilder.sort("id", SortOrder.ASC);
        sourceBuilder.from(from);
        sourceBuilder.size(fetchSize);
        sourceBuilder.highlighter(new HighlightBuilder().field("nickname").preTags("<b style='color:red'>").postTags("</b>"));
        List<UserSearchVO.UserAccount> userAccountList;
        boolean hasMore;
        try {
            SearchResponse response = restHighLevelClient.search(new SearchRequest(new String[]{ElasticsearchConstant.USER_INDEX_NAME}, sourceBuilder), RequestOptions.DEFAULT);
            userAccountList = extracted(response);
            hasMore = userAccountList.size() > size;
            if (hasMore) {
                userAccountList = userAccountList.subList(0, size);
            }
            UserContextDTO viewer = UserContext.getUserContext();
            if (viewer != null && !userAccountList.isEmpty()) {
                List<String> targetUserIds = userAccountList.stream().map(UserSearchVO.UserAccount::getId).collect(Collectors.toList());
                Set<String> followUserIds = stringRedisTemplate.opsForSet().members(RedisKeyConstant.USER_FOLLOW_KEY + viewer.getId().toString());
                Set<String> followerUserIds = getFollowedUser(targetUserIds);
                for (UserSearchVO.UserAccount userAccount : userAccountList) {
                    userAccount.setRelationship(getUserRelationship(userAccount.getId(), viewer.getId().toString(), followUserIds, followerUserIds));
                }
            }
        } catch (IOException e) {
            log.error("用户搜索失败, keyword: {}, page: {}, size: {}, error: {}", keyword, page, size, e.getMessage());
            throw new SearchException("搜索用户失败, 请稍后重试");
        }
        return UserSearchVO.builder()
                .items(userAccountList)
                .hasMore(hasMore)
                .build();
    }

    @Override
    public UserHomeVO getUserHome(Long userId) {
        // 登录上下文只在请求线程中可用，线程池任务只捕获访问者 ID。
        Long viewerId = UserContext.getUserContext().getId();
        UserHomeVO userHomeVO = new UserHomeVO();

        CompletableFuture<Void> getBasicInformationFuture = CompletableFuture.runAsync(() -> {
            UserAccount userAccount = userAccountMapper.selectById(userId);
            if (userAccount == null) {
                return;
            }
            userHomeVO.setId(userAccount.getId().toString());
            userHomeVO.setNickname(userAccount.getNickname());
            userHomeVO.setAvatarUrl(userAccount.getAvatarUrl());
            userHomeVO.setBio(userAccount.getBio());
            userHomeVO.setIsVerified(Integer.valueOf(1).equals(userAccount.getIsVerified()));
        }, threadPoolExecutor);

        CompletableFuture<Void> getAdditionalInformationFuture = CompletableFuture.runAsync(() -> {
            UserStats userStats = userStatsMapper.selectOne(new QueryWrapper<UserStats>().eq("user_id", userId));
            if (userStats == null) {
                return;
            }
            userHomeVO.setFollowerCount(userStats.getFollowerCount());
            userHomeVO.setFollowingCount(userStats.getFollowingCount());
            userHomeVO.setArticleCount(userStats.getArticleCount());
        }, threadPoolExecutor);

        CompletableFuture<Void> getRelationshipFuture = CompletableFuture.runAsync(() -> {
            if (viewerId.equals(userId)) {
                userHomeVO.setRelationship("SELF");
                return;
            }
            boolean following = Boolean.TRUE.equals(stringRedisTemplate.opsForSet()
                    .isMember(RedisKeyConstant.USER_FOLLOW_KEY + viewerId, userId.toString()));
            boolean followedByTarget = userFollowMapper.selectCount(new QueryWrapper<UserFollow>()
                    .eq("follower_id", userId).eq("followee_id", viewerId)) > 0;
            userHomeVO.setRelationship(relationship(following, followedByTarget));
        }, threadPoolExecutor);

        CompletableFuture.allOf(getBasicInformationFuture, getAdditionalInformationFuture, getRelationshipFuture).join();

        return userHomeVO;
    }

    @Override
    public UserSearchFollowVO getFollowing(Long userId, Long cursor, Integer size) {
        UserAccount userAccount = userAccountMapper.selectById(userId);
        if (userAccount == null) {
            return UserSearchFollowVO.builder().items(Collections.emptyList()).hasMore(false).cursor(null).build();
        }
        size = Math.min(size, MAX_PAGE_SIZE);

        LambdaQueryWrapper<UserFollow> lambdaQueryWrapper = new LambdaQueryWrapper<>();
        lambdaQueryWrapper.eq(UserFollow::getFollowerId, userId)
                .lt(cursor != null, UserFollow::getId, cursor)
                .orderByDesc(UserFollow::getId)
                .last("LIMIT " + (size + 1));

        List<UserFollow> userFollows = userFollowMapper.selectList(lambdaQueryWrapper);
        boolean hasMore = userFollows.size() > size;

        if (hasMore) {
            userFollows.remove(userFollows.size() - 1);
        }

        String nextCursor = hasMore ? String.valueOf(userFollows.get(userFollows.size() - 1).getId()) : null;

        Set<Long> followeeUserId = userFollows.stream().map(UserFollow::getFolloweeId).collect(Collectors.toSet());
        List<UserSearchFollowVO.UserAccount> items = Collections.emptyList();
        if (!followeeUserId.isEmpty()) {
            List<UserAccount> userAccountList = userAccountMapper.selectList(new QueryWrapper<UserAccount>().in("id", followeeUserId));
            items = userAccountList.stream().map(user -> UserSearchFollowVO.UserAccount.builder()
                    .id(user.getId().toString())
                    .nickname(user.getNickname())
                    .avatarUrl(user.getAvatarUrl())
                    .isVerified(user.getIsVerified().equals(1))
                    .build()).collect(Collectors.toList());
        }

        return UserSearchFollowVO.builder()
                .items(items)
                .hasMore(hasMore)
                .cursor(nextCursor)
                .build();
    }

    @Override
    public UserSearchFollowVO getFollowers(Long userId, Long cursor, Integer size) {
        UserAccount userAccount = userAccountMapper.selectById(userId);
        if (userAccount == null) {
            return UserSearchFollowVO.builder().items(Collections.emptyList()).hasMore(false).cursor(null).build();
        }
        size = Math.min(size, MAX_PAGE_SIZE);

        LambdaQueryWrapper<UserFollow> lambdaQueryWrapper = new LambdaQueryWrapper<>();
        lambdaQueryWrapper.eq(UserFollow::getFolloweeId, userId)
                .lt(cursor != null, UserFollow::getId, cursor)
                .orderByDesc(UserFollow::getId)
                .last("LIMIT " + (size + 1));

        List<UserFollow> userFollows = userFollowMapper.selectList(lambdaQueryWrapper);
        boolean hasMore = userFollows.size() > size;

        if (hasMore) {
            userFollows.remove(userFollows.size() - 1);
        }

        String nextCursor = hasMore ? String.valueOf(userFollows.get(userFollows.size() - 1).getId()) : null;

        Set<Long> followerUserId = userFollows.stream().map(UserFollow::getFollowerId).collect(Collectors.toSet());
        List<UserSearchFollowVO.UserAccount> items = Collections.emptyList();
        if (!followerUserId.isEmpty()) {
            List<UserAccount> userAccountList = userAccountMapper.selectList(new QueryWrapper<UserAccount>().in("id", followerUserId));
            items = userAccountList.stream().map(user -> UserSearchFollowVO.UserAccount.builder()
                    .id(user.getId().toString())
                    .nickname(user.getNickname())
                    .avatarUrl(user.getAvatarUrl())
                    .isVerified(user.getIsVerified().equals(1))
                    .build()).collect(Collectors.toList());
        }

        return UserSearchFollowVO.builder()
                .items(items)
                .hasMore(hasMore)
                .cursor(nextCursor)
                .build();
    }

    @Override
    public UserActivityVO getUserActivities(Long userId, Long cursor, Integer size) {
        UserAccount userAccount = userAccountMapper.selectById(userId);
        if (userAccount == null) {
            return UserActivityVO.builder().items(Collections.emptyList()).hasMore(false).nextCursor(null).build();
        }
        size = Math.min(size, MAX_PAGE_SIZE);

        LambdaQueryWrapper<ActivityEvent> lambdaQueryWrapper = new LambdaQueryWrapper<>();
        lambdaQueryWrapper.eq(ActivityEvent::getActorUserId, userId)
                .lt(cursor != null, ActivityEvent::getId, cursor)
                .orderByDesc(ActivityEvent::getId)
                .last("LIMIT " + (size + 1));

        // 过滤掉非公开动态
        if (!UserContext.getUserContext().getId().equals(userId)) {
            lambdaQueryWrapper.eq(ActivityEvent::getVisibility, 1);
        }

        List<ActivityEvent> activityEvents = activityEventMapper.selectList(lambdaQueryWrapper);
        boolean hasMore = activityEvents.size() > size;

        if (hasMore) {
            activityEvents.remove(activityEvents.size() - 1);
        }
        String nextCursor = hasMore ? String.valueOf(activityEvents.get(activityEvents.size() - 1).getId()) : null;

        List<String> targetUserIds = activityEvents.stream().filter(event -> event.getActionType().equals(ActivityTypeEnum.USER_FOLLOW.code))
                .map(event -> event.getTargetId().toString()).collect(Collectors.toList());
        Map<String, UserAccountVO> userAccountVOMap;
        if (!targetUserIds.isEmpty()) {
            List<UserAccount> userAccountList = userAccountMapper.selectList(new QueryWrapper<UserAccount>().in("id", targetUserIds));
            Set<String> followerIdSet = stringRedisTemplate.opsForSet().members(RedisKeyConstant.USER_FOLLOW_KEY + UserContext.getUserContext().getId().toString());
            Set<String> followedUser = getFollowedUser(targetUserIds);
            userAccountVOMap = userAccountList.stream().map(user -> UserAccountVO.builder()
                    .id(user.getId().toString())
                    .nickname(user.getNickname())
                    .avatarUrl(user.getAvatarUrl())
                    .isVerified(user.getIsVerified().equals(1))
                    .relationship(getUserRelationship(user.getId().toString(), UserContext.getUserContext().getId().toString(), followerIdSet, followedUser))
                    .build()).collect(Collectors.toMap(UserAccountVO::getId, user -> user));
        } else {
            userAccountVOMap = new HashMap<>();
        }

        List<UserActivityVO.Item> items = activityEvents.stream().map(event -> UserActivityVO.Item.builder()
                .id(event.getId().toString())
                .actionType(event.getActionType())
                .targetType(event.getTargetType())
                .targetId(event.getTargetId().toString())
                .targetUser(event.getActionType().equals(ActivityTypeEnum.USER_FOLLOW.code) ? userAccountVOMap.get(event.getTargetId().toString()) : null)
                .articleId(event.getArticleId())
                .contentExcerptSnapshot(event.getContentExcerptSnapshot())
                .targetTitleSnapshot(event.getTargetTitleSnapshot())
                .createdAt(event.getCreatedAt()).build()).collect(Collectors.toList());

        return UserActivityVO.builder()
                .items(items)
                .hasMore(hasMore)
                .nextCursor(nextCursor)
                .build();
    }

    private String nicknameContainsPattern(String keyword) {
        String escaped = keyword.replace("\\", "\\\\").replace("*", "\\*").replace("?", "\\?");
        return "*" + escaped + "*";
    }

    private FunctionScoreQueryBuilder scoreUsers(BoolQueryBuilder query) {
        FunctionScoreQueryBuilder.FilterFunctionBuilder[] scoreFunctions = {
                new FunctionScoreQueryBuilder.FilterFunctionBuilder(
                        ScoreFunctionBuilders.fieldValueFactorFunction("follower_count")
                                .modifier(FieldValueFactorFunction.Modifier.LN1P)
                                .missing(0)
                                .setWeight(FOLLOWER_SCORE_WEIGHT)),
                new FunctionScoreQueryBuilder.FilterFunctionBuilder(
                        ScoreFunctionBuilders.fieldValueFactorFunction("article_count")
                                .modifier(FieldValueFactorFunction.Modifier.LN1P)
                                .missing(0)
                                .setWeight(ARTICLE_SCORE_WEIGHT))
        };
        return QueryBuilders.functionScoreQuery(query, scoreFunctions)
                .scoreMode(FunctionScoreQuery.ScoreMode.SUM)
                .boostMode(CombineFunction.SUM)
                .maxBoost(MAX_ACTIVITY_BOOST);
    }

    private List<UserSearchVO.UserAccount> extracted (SearchResponse searchResponse) {
        SearchHits searchHits = searchResponse.getHits();
        log.info("用户搜索总数: {}", searchHits.getTotalHits());
        SearchHit[] hits = searchHits.getHits();
        List<UserSearchVO.UserAccount> userAccountList = new ArrayList<>();
        if (hits != null) {
            for (SearchHit hit : hits) {
                String sourceAsString = hit.getSourceAsString();
                UserToElasticsearchVO userToElasticsearchVO = JSON.parseObject(sourceAsString, UserToElasticsearchVO.class);
                userAccountList.add(UserSearchVO.UserAccount.builder()
                        .id(userToElasticsearchVO.getId())
                        .nickname(userToElasticsearchVO.getNickname())
                        .avatarUrl(userToElasticsearchVO.getAvatarUrl())
                        .isVerified(Boolean.TRUE.equals(userToElasticsearchVO.getIsVerified()))
                        .followerCount(userToElasticsearchVO.getFollowerCount() == null ? 0L : userToElasticsearchVO.getFollowerCount())
                        .articleCount(userToElasticsearchVO.getArticleCount() == null ? 0L : userToElasticsearchVO.getArticleCount())
                        .build());
            }
        }
        return userAccountList;
    }

    private String relationship(boolean following, boolean followedByTarget) {
        if (following) {
            return followedByTarget ? "MUTUAL" : "FOLLOWING";
        }
        return followedByTarget ? "FOLLOWER" : "NOT_FOLLOWING";
    }

    private String getUserRelationship(String userId, String viewerId, Set<String> followUserIdSet, Set<String> followerUserIdSet) {
        boolean isFollow = false;
        boolean isFollower = false;

        if (followUserIdSet != null) {
            isFollow = followUserIdSet.contains(userId);
        }
        if (followerUserIdSet != null) {
            isFollower = followerUserIdSet.contains(userId);
        }

        if (isFollow && isFollower) return "MUTUAL";
        if (isFollow) return "FOLLOWING";
        if (isFollower) return "FOLLOWER";
        if (viewerId.equals(userId)) return "SELF";
        return "NOT_FOLLOWING";
    }

    private static UserToElasticsearchVO getUserToElasticsearchVO(UserAccount userAccount, UserStats userStats) {
        UserToElasticsearchVO userToElasticsearchVO = new UserToElasticsearchVO();
        userToElasticsearchVO.setId(userAccount.getId().toString());
        userToElasticsearchVO.setPhone(userAccount.getPhone());
        userToElasticsearchVO.setIsVerified(Integer.valueOf(1).equals(userAccount.getIsVerified()));
        userToElasticsearchVO.setNickname(userAccount.getNickname());
        userToElasticsearchVO.setAvatarUrl(userAccount.getAvatarUrl());
        userToElasticsearchVO.setAccountStatus(userAccount.getAccountStatus().toString());
        userToElasticsearchVO.setArticleCount(userStats.getArticleCount());
        return userToElasticsearchVO;
    }

    private String trim(String keyword) {
        if (keyword == null || keyword.isEmpty()) {
            return "";
        }
        return keyword.trim();
    }
}
