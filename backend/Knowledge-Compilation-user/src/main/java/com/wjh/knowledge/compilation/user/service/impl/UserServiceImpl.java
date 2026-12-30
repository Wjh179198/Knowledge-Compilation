package com.wjh.knowledge.compilation.user.service.impl;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.wjh.knowledge.compilation.user.client.ArticleClient;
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
import com.wjh.knowledge.compilation.user.enums.NotificationTypeEnum;
import com.wjh.knowledge.compilation.user.exception.SearchException;
import com.wjh.knowledge.compilation.user.mapper.*;
import com.wjh.knowledge.compilation.user.result.Result;
import com.wjh.knowledge.compilation.user.service.NotificationStreamService;
import com.wjh.knowledge.compilation.user.service.UserService;
import com.wjh.knowledge.compilation.user.vo.*;
import com.wjh.knowledge.compilation.user.vo.client.ArticleVO;
import com.wjh.knowledge.compilation.user.vo.kafka.NotificationMessage;
import com.wjh.knowledge.compilation.user.vo.kafka.UserFollowVO;
import com.wjh.knowledge.compilation.user.vo.kafka.UserToElasticsearchVO;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.StringUtils;
import org.apache.kafka.clients.consumer.ConsumerRecord;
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
import org.elasticsearch.search.SearchHit;
import org.elasticsearch.search.SearchHits;
import org.elasticsearch.search.builder.SearchSourceBuilder;
import org.elasticsearch.search.fetch.subphase.highlight.HighlightBuilder;
import org.elasticsearch.search.sort.SortOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationAdapter;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.Instant;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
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

    private static final int FEED_BATCH_SIZE = 500;

    // 按发布时间升序淘汰，-1001 表示从尾部数第 1001 个成员（含）。
    private static final DefaultRedisScript<Long> ADD_TO_INBOX = new DefaultRedisScript<>(
            "redis.call('ZADD', KEYS[1], unpack(ARGV)); " +
            "return redis.call('ZREMRANGEBYRANK', KEYS[1], 0, -1001)", Long.class);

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
    @Autowired
    private RestHighLevelClient restHighLevelClient;
    @Autowired
    private ActivityEventMapper activityEventMapper;
    @Autowired
    private ThreadPoolExecutor threadPoolExecutor;
    @Autowired
    private ArticleClient articleClient;
    @Autowired
    private NotificationMapper notificationMapper;
    @Autowired
    private NotificationStreamService notificationStreams;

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
        // 发送用户更新消息
        UserToElasticsearchVO userToElasticsearchVO = getUserToElasticsearchVO(userAccount);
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
        Integer count = userFollowMapper.selectCount(new QueryWrapper<UserFollow>().eq("follower_id", currentUser.getId()).eq("followee_id", userId));
        if (count > 0) {
            log.warn("用户{}关注用户{}失败, 由于重复关注", currentUser.getId(), userId);
            throw new RuntimeException("关注失败, 不能重复关注");
        }
        userFollowMapper.insert(UserFollow.builder().followerId(currentUser.getId()).followeeId(userId).createdAt(LocalDateTime.now()).build());
        changeCounts(currentUser.getId(), userId, 1);
        ActivityEvent activity = ActivityEvent.builder()
                .actorUserId(currentUser.getId())
                .actionType(ActivityTypeEnum.USER_FOLLOW.code)
                .targetId(userId)
                .targetType(ActivityTargetType.USER.code).visibility(1)
                .createdAt(LocalDateTime.now()).build();
        if (activityEventMapper.insert(activity) != 1 || activity.getId() == null) {
            throw new IllegalStateException("关注动态写入失败");
        }
        sendFollowAfterCommit(currentUser.getId(), userId, "1");
        sendAfterCommit(KafkaConstant.NOTIFICATION_TOPIC_NAME, userId.toString(), NotificationMessage.builder()
                .eventId(activity.getId()).receiverUserId(userId)
                .notificationType(NotificationTypeEnum.FOLLOW.code)
                .createdAt(activity.getCreatedAt()).build());
        return followResponse(currentUser.getId(), userId, true);
    }

    private void changeCounts(Long followerId, Long followeeId, int delta) {
        if (userStatsMapper.changeFollowingCount(followerId, delta) != 1
                || userStatsMapper.changeFollowerCount(followeeId, delta) != 1) {
            throw new IllegalStateException("用户统计记录不存在");
        }
    }

    private boolean follows(long followerId, long followeeId) {
        return userFollowMapper.selectCount(new QueryWrapper<UserFollow>()
                .eq("follower_id", followerId).eq("followee_id", followeeId)) > 0;
    }

    private FollowResponseVO followResponse(Long viewerId, Long userId, boolean following) {
        return FollowResponseVO.builder().relationship(relationship(following, follows(userId, viewerId)))
                .followerCount(userStatsMapper.selectById(userId).getFollowerCount()).build();
    }

    private void sendFollowAfterCommit(Long followerId, Long followeeId, String type) {
        UserFollowVO message = UserFollowVO.builder().followerId(followerId.toString())
                .followeeId(followeeId.toString()).type(type).build();
        sendAfterCommit(KafkaConstant.USER_FOLLOW_TOPIC_NAME, message.getFolloweeId(), message);
    }

    private void sendAfterCommit(String topic, String key, Object message) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronizationAdapter() {
            @Override
            public void afterCommit() {
                try {
                    kafkaTemplate.send(topic, key, JSON.toJSONString(message))
                            .addCallback(result -> {}, error -> log.error("消息发送失败 topic={} message={}", topic, message, error));
                } catch (RuntimeException error) {
                    log.error("消息发送失败 topic={} message={}", topic, message, error);
                }
            }
        });
    }

    @Override
    public void sync(UserFollowVO event) throws IOException {
        long followerId = Long.parseLong(event.getFollowerId());
        long followeeId = Long.parseLong(event.getFolloweeId());
        // 消息仅用于触发同步，迟到的关注、取关消息都以数据库当前状态为准。
        UserStats stats = userStatsMapper.selectById(followeeId);
        if (stats == null || stats.getFollowerCount() == null) {
            throw new IllegalStateException("缺少粉丝统计: " + followeeId);
        }
        syncFollowerCount(followeeId, stats.getFollowerCount());

        boolean following = follows(followerId, followeeId);
        String key = RedisKeyConstant.USER_FOLLOW_KEY + followerId;
        if (following) {
            stringRedisTemplate.opsForSet().add(key, String.valueOf(followeeId));
        } else {
            stringRedisTemplate.opsForSet().remove(key, String.valueOf(followeeId));
        }

        boolean verified = isVerified(followeeId);
        String verifiedKey = RedisKeyConstant.USER_FOLLOW_VERIFY_KEY + followerId;
        if (verified && following) {
            // 旧账号首次写入或缓存被清空时，补入此前已关注的大 V。
            if (Boolean.FALSE.equals(stringRedisTemplate.hasKey(verifiedKey))) {
                List<Long> ids = userFollowMapper.verifiedFollowees(followerId);
                if (!ids.isEmpty()) {
                    stringRedisTemplate.opsForSet().add(verifiedKey, ids.stream().map(String::valueOf).toArray(String[]::new));
                }
            } else {
                stringRedisTemplate.opsForSet().add(verifiedKey, String.valueOf(followeeId));
            }
        } else {
            stringRedisTemplate.opsForSet().remove(verifiedKey, String.valueOf(followeeId));
        }

        // 大 V 文章统一读时拉取；取关仍清理旧策略可能留下的收件箱记录。
        if (!following || !verified) {
            syncInbox(followerId, followeeId, following);
        }
    }

    void syncFollowerCount(long userId, long count) throws IOException {
        UpdateRequest request = new UpdateRequest(ElasticsearchConstant.USER_INDEX_NAME, "_doc", String.valueOf(userId))
                .doc("follower_count", count).retryOnConflict(3);
        restHighLevelClient.update(request, RequestOptions.DEFAULT);
    }

    private boolean isVerified(long id) {
        UserAccount account = userAccountMapper.selectById(id);
        if (account == null) throw new IllegalStateException("用户不存在: " + id);
        return Integer.valueOf(1).equals(account.getIsVerified());
    }

    private void syncInbox(long viewerId, long authorId, boolean add) {
        String key = RedisKeyConstant.USER_FOLLOW_ARTICLE_KEY + viewerId;
        Long beforeId = null;
        while (true) {
            // 关注和取关都遍历全部文章。ID 仅用于翻页，收件箱按发布时间排序。
            Result<List<ArticleVO>> result = articleClient.getArticleIdsByUserId(
                    String.valueOf(authorId), FEED_BATCH_SIZE, beforeId, false);
            if (result == null || !Integer.valueOf(200).equals(result.getCode()) || result.getData() == null) {
                throw new IllegalStateException("查询作者文章失败: " + authorId);
            }
            List<ArticleVO> articles = result.getData();
            if (articles.isEmpty()) return;
            long lastId = Long.parseLong(articles.get(articles.size() - 1).getArticleId());
            if (beforeId != null && lastId >= beforeId) throw new IllegalStateException("文章分页游标无效");
            if (add) {
                Object[] args = new Object[articles.size() * 2];
                int i = 0;
                for (ArticleVO article : articles) {
                    long score = article.getPublishTime().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                    args[i++] = Long.toString(score);
                    args[i++] = article.getArticleId();
                }
                stringRedisTemplate.execute(ADD_TO_INBOX, Collections.singletonList(key), args);
            } else {
                stringRedisTemplate.opsForZSet().remove(key, articles.stream().map(ArticleVO::getArticleId).toArray());
            }
            if (articles.size() < FEED_BATCH_SIZE) return;
            beforeId = lastId;
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public FollowResponseVO unfollow(Long userId) {
        Long viewerId = UserContext.getUserContext().getId();
        if (viewerId.equals(userId)) {
            throw new IllegalArgumentException("不能取关自己");
        }
        boolean idExist = userAccountMapper.selectCount(new QueryWrapper<UserAccount>().eq("id", userId)) > 0;
        if (!idExist) {
            throw new IllegalArgumentException("用户不存在");
        }
        int deleted = userFollowMapper.delete(new QueryWrapper<UserFollow>()
                .eq("follower_id", viewerId).eq("followee_id", userId));
        if (deleted > 0) {
            changeCounts(viewerId, userId, -1);
            activityEventMapper.markDeleted(viewerId, ActivityTypeEnum.USER_FOLLOW.code, ActivityTargetType.USER.code, userId);
            sendFollowAfterCommit(viewerId, userId, "0");
        }
        return followResponse(viewerId, userId, false);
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
            return UserSearchFollowVO.builder().items(Collections.emptyList()).hasMore(false).nextCursor(null).build();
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
                .nextCursor(nextCursor)
                .build();
    }

    @Override
    public UserSearchFollowVO getFollowers(Long userId, Long cursor, Integer size) {
        UserAccount userAccount = userAccountMapper.selectById(userId);
        if (userAccount == null) {
            return UserSearchFollowVO.builder().items(Collections.emptyList()).hasMore(false).nextCursor(null).build();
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
                .nextCursor(nextCursor)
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
                .eq(ActivityEvent::getIsDeleted, 0)
                .lt(cursor != null, ActivityEvent::getId, cursor)
                .orderByDesc(ActivityEvent::getId)
                .last("LIMIT " + (size + 1));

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

    @Override
    public void listenNotification(ConsumerRecord<String, String> record) {
        NotificationMessage message = JSON.parseObject(record.value(), NotificationMessage.class);
        Map<Long, Integer> recipients = new LinkedHashMap<>();
        if (message.getReceiverUserId() != null) {
            recipients.put(message.getReceiverUserId(), message.getNotificationType());
        }
        if (message.getMentions() != null) {
            for (String mention : message.getMentions()) {
                // 同一人重复被提及或同时收到评论、回复时，只发一条提及通知。
                recipients.put(Long.parseLong(mention), NotificationTypeEnum.MENTION_COMMENT.code);
            }
        }
        if (recipients.isEmpty()) throw new IllegalArgumentException("通知消息缺少接收者");
        List<Notification> notifications = new ArrayList<>(recipients.size());
        recipients.forEach((userId, type) -> notifications.add(Notification.builder()
                .receiverUserId(userId).notificationType(type)
                .eventId(message.getEventId()).createdAt(message.getCreatedAt()).build()));
        try {
            if (notifications.size() == 1) {
                notificationMapper.insert(notifications.get(0));
            } else {
                notificationMapper.batchInsert(notifications);
            }
        } catch (DuplicateKeyException duplicate) {
            return;
        }
        for (Notification notification : notifications) {
            publishUnreadNotification(notification);
        }
    }

    private void publishUnreadNotification(Notification notification) {
        Long userId = notification.getReceiverUserId();
        Long notificationId = notification.getId();
        String key = RedisKeyConstant.USER_NOTIFICATION_KEY + userId;
        updateUnreadCache(key, () -> {
            // 缓存丢失时不能仅写入新通知，否则之前的未读会被漏计。
            if (cacheReady(key)) stringRedisTemplate.opsForSet().add(key, notificationId.toString());
        });
        notificationStreams.publish(userId, notificationId);
    }

    @Override
    public NotificationFeedVO getNotifications(Integer size, String cursor) {
        if (size == null || size <= 0 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("页大小不合法");
        }
        Long userId = UserContext.getUserContext().getId();
        QueryWrapper<Notification> query = new QueryWrapper<Notification>().eq("receiver_user_id", userId);
        if (cursor != null) {
            if (!cursor.matches("[0-9]{1,13}:[1-9][0-9]{0,18}")) throw new IllegalArgumentException("游标无效");
            int split = cursor.indexOf(':');
            LocalDateTime time = LocalDateTime.ofInstant(Instant.ofEpochMilli(Long.parseLong(cursor.substring(0, split))),
                    ZoneId.systemDefault());
            long id = Long.parseLong(cursor.substring(split + 1));
            query.and(q -> q.lt("created_at", time).or(same -> same.eq("created_at", time).lt("id", id)));
        }
        List<Notification> rows = notificationMapper.selectList(
                query.orderByDesc("created_at", "id").last("LIMIT " + (size + 1)));
        boolean hasMore = rows.size() > size;
        String next = null;
        if (hasMore) {
            rows = rows.subList(0, size);
            Notification last = rows.get(size - 1);
            next = last.getCreatedAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() + ":" + last.getId();
        }
        Set<Long> eventIds = rows.stream().map(Notification::getEventId).collect(Collectors.toSet());
        // 历史通知按事件 ID 还原当时的内容，取消操作仅从动态列表中移除该事件。
        Map<Long, ActivityEvent> events = eventIds.isEmpty() ? Collections.emptyMap() :
                activityEventMapper.selectBatchIds(eventIds).stream().collect(Collectors.toMap(ActivityEvent::getId, e -> e));
        Set<Long> actors = events.values().stream().map(ActivityEvent::getActorUserId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, UserAccount> accounts = actors.isEmpty() ? Collections.emptyMap() :
                userAccountMapper.selectList(new QueryWrapper<UserAccount>().select("id", "nickname", "avatar_url")
                        .in("id", actors)).stream().collect(Collectors.toMap(UserAccount::getId, a -> a));
        List<NotificationVO> items = new ArrayList<>();
        for (Notification row : rows) {
            NotificationVO.NotificationVOBuilder item = NotificationVO.builder()
                    .id(row.getId().toString()).eventId(row.getEventId().toString())
                    .notificationType(row.getNotificationType())
                    .readAt(notificationTime(row.getReadAt())).createdAt(notificationTime(row.getCreatedAt()));
            ActivityEvent event = events.get(row.getEventId());
            if (event != null) {
                item.articleId(Objects.toString(event.getArticleId(), null)).targetTitleSnapshot(event.getTargetTitleSnapshot());
                if (row.getNotificationType() != NotificationTypeEnum.ARTICLE_FAVORITE.code) {
                    item.contentExcerptSnapshot(event.getContentExcerptSnapshot());
                    UserAccount actor = accounts.get(event.getActorUserId());
                    if (actor != null) {
                        item.actorUserId(actor.getId().toString()).actorNickname(actor.getNickname())
                                .actorAvatarUrl(actor.getAvatarUrl());
                    }
                }
            }
            items.add(item.build());
        }
        return NotificationFeedVO.builder().items(items).hasMore(hasMore).nextCursor(next).build();
    }

    private String notificationTime(LocalDateTime time) {
        return time == null ? null : time.atZone(ZoneId.systemDefault()).toInstant().toString();
    }

    @Override
    public Map<String, Long> getNotificationsUnreadCount() {
        long userId = UserContext.getUserContext().getId();
        return Collections.singletonMap("unreadCount", unreadCount(userId));
    }

    @Override
    public Map<String, Long> readNotification(Long notificationId) {
        if (notificationId == null || notificationId <= 0) throw new IllegalArgumentException("通知 ID 无效");
        long userId = UserContext.getUserContext().getId();
        int changed = notificationMapper.markRead(userId, notificationId, LocalDateTime.now());
        if (changed == 0 && notificationMapper.countOwned(userId, notificationId) == 0) {
            throw new NoSuchElementException("通知不存在");
        }
        String key = RedisKeyConstant.USER_NOTIFICATION_KEY + userId;
        updateUnreadCache(key, () -> stringRedisTemplate.opsForSet().remove(key, notificationId.toString()));
        if (changed > 0) notificationStreams.publishRead(userId, notificationId);
        return Collections.singletonMap("unreadCount", unreadCount(userId));
    }

    @Override
    public Map<String, Long> readAllNotifications() {
        long userId = UserContext.getUserContext().getId();
        int changed = notificationMapper.batchUpdateReadAt(LocalDateTime.now(), userId);
        String key = RedisKeyConstant.USER_NOTIFICATION_KEY + userId;
        updateUnreadCache(key, () -> stringRedisTemplate.delete(key));
        if (changed > 0) notificationStreams.publishRead(userId, null);
        return Collections.singletonMap("unreadCount", notificationMapper.countUnread(userId));
    }

    @Override
    public List<Long> getFollowers(Long userId) {
        List<UserFollow> userFollowList = userFollowMapper.selectList(new QueryWrapper<UserFollow>().eq("followee_id", userId));
        return userFollowList.stream().map(UserFollow::getFollowerId).collect(Collectors.toList());
    }

    @Override
    public UserMutualVO getMutualFollows (Integer size, String cursor) {
        Long currentUserId = UserContext.getUserContext().getId();
        Set<String> followUserIds = stringRedisTemplate.opsForSet().members(RedisKeyConstant.USER_FOLLOW_KEY + currentUserId.toString());
        if (followUserIds == null || followUserIds.isEmpty()) {
            return UserMutualVO.builder().items(Collections.emptyList()).hasMore(false).nextCursor(null).build();
        }
        List<Long> followUserIdsList = followUserIds.stream().map(Long::parseLong).collect(Collectors.toList());
        LambdaQueryWrapper<UserFollow> lambdaQueryWrapper = new LambdaQueryWrapper<>();
        lambdaQueryWrapper.eq(UserFollow::getFolloweeId, currentUserId);
        lambdaQueryWrapper.in(UserFollow::getFollowerId, followUserIdsList);
        if (StringUtils.isNotBlank(cursor)) {
            lambdaQueryWrapper.lt(UserFollow::getId, Long.parseLong(cursor));
        }
        lambdaQueryWrapper.orderByDesc(UserFollow::getId).last("LIMIT " + (size + 1));
        List<UserFollow> userFollowList = userFollowMapper.selectList(lambdaQueryWrapper);
        if (userFollowList == null || userFollowList.isEmpty()) {
            return UserMutualVO.builder().items(Collections.emptyList()).hasMore(false).nextCursor(null).build();
        }
        List<Long> mutualUserIds = userFollowList.stream().map(UserFollow::getFollowerId).collect(Collectors.toList());
        List<UserAccount> userAccountList = userAccountMapper.selectList(new QueryWrapper<UserAccount>().in("id", mutualUserIds));
        if (userAccountList == null || userAccountList.isEmpty()) {
            return UserMutualVO.builder().items(Collections.emptyList()).hasMore(false).nextCursor(null).build();
        }
        List<UserContextDTO> items = userAccountList.stream().map(userAccount -> UserContextDTO.builder().id(userAccount.getId())
                .avatarUrl(userAccount.getAvatarUrl())
                .nickname(userAccount.getNickname())
                .isVerified(userAccount.getIsVerified() == 1).build()).collect(Collectors.toList());
        boolean hasMore = items.size() > size;
        if (hasMore) {
            items.remove(items.size() - 1);
        }
        String nextCursor = hasMore ? String.valueOf(userFollowList.get(size - 1).getId()) : null;
        return UserMutualVO.builder().items(items).hasMore(hasMore).nextCursor(nextCursor).build();
    }

    // 仅信任完整回填后设置过期时间的集合。旧版本遗留的永久集合在首次读取时重建。
    private boolean cacheReady(String key) {
        Long ttl = stringRedisTemplate.getExpire(key);
        return ttl != null && ttl > 0;
    }

    private long unreadCount(long userId) {
        String key = RedisKeyConstant.USER_NOTIFICATION_KEY + userId;
        try {
            if (cacheReady(key)) {
                Long count = stringRedisTemplate.opsForSet().size(key);
                if (count != null && count > 0) return count;
            }
        } catch (DataAccessException e) {
            log.warn("未读缓存不可用，回查数据库 userId={}", userId);
            return notificationMapper.countUnread(userId);
        }
        // 超大未读集合直接走索引计数，避免一次全量加载到内存。
        int limit = 1000;
        long count = notificationMapper.countUnread(userId);
        if (count > limit) return count;
        List<Long> ids = count == 0 ? Collections.emptyList() : notificationMapper.unreadIds(userId, limit);
        updateUnreadCache(key, () -> {
            stringRedisTemplate.delete(key);
            if (!ids.isEmpty()) {
                stringRedisTemplate.opsForSet().add(key, ids.stream().map(String::valueOf).toArray(String[]::new));
                stringRedisTemplate.expire(key, 10, TimeUnit.MINUTES);
            }
        });
        return count;
    }

    private void updateUnreadCache(String key, Runnable update) {
        try {
            update.run();
        } catch (DataAccessException e) {
            log.warn("更新未读缓存失败，尝试失效缓存 key={}", key, e);
            try {
                stringRedisTemplate.delete(key);
            } catch (DataAccessException ignored) {
                log.warn("未读缓存不可用，等待过期 key={}", key);
            }
        }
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

    private static UserToElasticsearchVO getUserToElasticsearchVO(UserAccount userAccount) {
        UserToElasticsearchVO userToElasticsearchVO = new UserToElasticsearchVO();
        userToElasticsearchVO.setId(userAccount.getId().toString());
        userToElasticsearchVO.setPhone(userAccount.getPhone());
        userToElasticsearchVO.setIsVerified(Integer.valueOf(1).equals(userAccount.getIsVerified()));
        userToElasticsearchVO.setNickname(userAccount.getNickname());
        userToElasticsearchVO.setAvatarUrl(userAccount.getAvatarUrl());
        userToElasticsearchVO.setAccountStatus(userAccount.getAccountStatus().toString());
        return userToElasticsearchVO;
    }

    private String trim(String keyword) {
        if (keyword == null || keyword.isEmpty()) {
            return "";
        }
        return keyword.trim();
    }
}
