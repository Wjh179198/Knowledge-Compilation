package com.wjh.knowledge.compilation.user.service.impl;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.wjh.knowledge.compilation.user.constant.ElasticsearchConstant;
import com.wjh.knowledge.compilation.user.constant.KafkaConstant;
import com.wjh.knowledge.compilation.user.constant.RedisKeyConstant;
import com.wjh.knowledge.compilation.user.context.UserContext;
import com.wjh.knowledge.compilation.user.dto.UpdatePasswordRequestDTO;
import com.wjh.knowledge.compilation.user.dto.UpdateProfileRequestDTO;
import com.wjh.knowledge.compilation.user.dto.UserContextDTO;
import com.wjh.knowledge.compilation.user.entity.UserAccount;
import com.wjh.knowledge.compilation.user.entity.UserFollow;
import com.wjh.knowledge.compilation.user.entity.UserStats;
import com.wjh.knowledge.compilation.user.exception.SearchException;
import com.wjh.knowledge.compilation.user.mapper.UserAccountMapper;
import com.wjh.knowledge.compilation.user.mapper.UserFollowMapper;
import com.wjh.knowledge.compilation.user.mapper.UserStatsMapper;
import com.wjh.knowledge.compilation.user.result.Result;
import com.wjh.knowledge.compilation.user.service.UserService;
import com.wjh.knowledge.compilation.user.vo.CurrentUserVO;
import com.wjh.knowledge.compilation.user.vo.FollowResponseVO;
import com.wjh.knowledge.compilation.user.vo.UserSearchVO;
import com.wjh.knowledge.compilation.user.vo.kafka.UserFollowVO;
import com.wjh.knowledge.compilation.user.vo.kafka.UserToElasticsearchVO;
import lombok.extern.slf4j.Slf4j;
import org.elasticsearch.action.search.SearchRequest;
import org.elasticsearch.action.search.SearchResponse;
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
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.*;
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

    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public FollowResponseVO unfollow(Long userId) {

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
                        .followerCount(userToElasticsearchVO.getFollowerCount() == null ? 0L : Long.parseLong(userToElasticsearchVO.getFollowerCount()))
                        .articleCount(userToElasticsearchVO.getArticleCount() == null ? 0L : Long.parseLong(userToElasticsearchVO.getArticleCount()))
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
        userToElasticsearchVO.setIsVerified(userAccount.getIsVerified().toString());
        userToElasticsearchVO.setNickname(userAccount.getNickname());
        userToElasticsearchVO.setAvatarUrl(userAccount.getAvatarUrl());
        userToElasticsearchVO.setAccountStatus(userAccount.getAccountStatus().toString());
        userToElasticsearchVO.setArticleCount(userStats.getArticleCount().toString());
        return userToElasticsearchVO;
    }

    private String trim(String keyword) {
        if (keyword == null || keyword.isEmpty()) {
            return "";
        }
        return keyword.trim();
    }
}
