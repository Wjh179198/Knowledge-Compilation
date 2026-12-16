package com.wjh.knowledge.compilation.search.service.impl;

import com.alibaba.fastjson.JSON;
import com.wjh.knowledge.compilation.search.constant.ElasticsearchConstant;
import com.wjh.knowledge.compilation.search.constant.RedisKeyConstant;
import com.wjh.knowledge.compilation.search.context.UserContext;
import com.wjh.knowledge.compilation.search.dto.UserContextDTO;
import com.wjh.knowledge.compilation.search.exception.SearchException;
import com.wjh.knowledge.compilation.search.service.SearchService;
import com.wjh.knowledge.compilation.search.vo.UserSearchVO;
import com.wjh.knowledge.compilation.search.vo.UserToElasticsearchVO;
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
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Service
@Slf4j
public class SearchServiceImpl implements SearchService {

    private static final float FOLLOWER_SCORE_WEIGHT = 0.05f;
    private static final float ARTICLE_SCORE_WEIGHT = 0.08f;
    private static final float MAX_ACTIVITY_BOOST = 1.0f;

    @Autowired
    private RestHighLevelClient restHighLevelClient;
    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Override
    public UserSearchVO searchUser(String keyword, Integer page, Integer size) {
        SearchSourceBuilder sourceBuilder = new SearchSourceBuilder();
        BoolQueryBuilder boolQuery = QueryBuilders.boolQuery();
        keyword = trim(keyword);
        if (keyword.isEmpty() || keyword.length() > 64) {
            log.warn("用户搜索关键字为空或长度超过64");
            throw new IllegalArgumentException("用户搜索关键字为空或长度超过64");
        }
        boolQuery.must(QueryBuilders.matchQuery("nickname", keyword.trim()));
        boolQuery.filter(QueryBuilders.termQuery("account_status", "1"));
        sourceBuilder.query(scoreUsers(boolQuery));
        sourceBuilder.sort("_score", SortOrder.DESC);
        sourceBuilder.sort("id", SortOrder.ASC);
        sourceBuilder.from((page - 1) * size);
        sourceBuilder.size(size + 1);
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
                String viewerId = viewer.getId().toString();
                Set<String> followUserIds = stringRedisTemplate.opsForSet().members(RedisKeyConstant.USER_FOLLOW_KEY + viewerId);
                Set<String> followerUserIds = stringRedisTemplate.opsForSet().members(RedisKeyConstant.USER_FOLLOWER_KEY + viewerId);
                for (UserSearchVO.UserAccount userAccount : userAccountList) {
                    userAccount.setRelationship(getUserRelationship(userAccount.getId(), viewerId, followUserIds, followerUserIds));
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

    private String trim(String keyword) {
        if (keyword == null || keyword.isEmpty()) {
            return "";
        }
        return keyword.trim();
    }
}
