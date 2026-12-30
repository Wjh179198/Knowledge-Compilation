package com.wjh.knowledge.compilation.article.service;

import com.wjh.knowledge.compilation.article.client.UserAudienceClient;
import com.wjh.knowledge.compilation.article.constant.RedisKeyConstant;
import com.wjh.knowledge.compilation.article.dto.ArticleAudiencePage;
import com.wjh.knowledge.compilation.article.entity.Article;
import com.wjh.knowledge.compilation.article.mapper.ArticleMapper;
import com.wjh.knowledge.compilation.article.mapper.ArticleStatsMapper;
import com.wjh.knowledge.compilation.article.result.Result;
import com.wjh.knowledge.compilation.article.vo.kafka.ArticleDeleteVO;
import com.wjh.knowledge.compilation.article.vo.kafka.ArticleToElasticsearchVO;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.connection.ReturnType;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class ArticlePublicationService {

    // 与关注回填保持一致，每个收件箱只保留发布时间最新的 1000 篇。
    private static final byte[] ADD_TO_INBOX = (
            "redis.call('ZADD', KEYS[1], ARGV[1], ARGV[2]); " +
            "return redis.call('ZREMRANGEBYRANK', KEYS[1], 0, -1001)").getBytes(StandardCharsets.UTF_8);
    private final ArticleMapper mapper;
    private final UserAudienceClient users;
    private final StringRedisTemplate redis;
    private final ArticleSearchIndex searchIndex;
    private final ArticleStatsMapper stats;

    public void syncCommentCount(long articleId) throws IOException {
        Long count = stats.selectCommentCount(articleId);
        if (count == null && mapper.selectById(articleId) == null) return;
        if (count == null || count < 0) {
            throw new IllegalStateException("文章评论数无效 articleId=" + articleId);
        }
        searchIndex.updateCommentCount(Long.toString(articleId), count);
    }

    public void process(ArticleToElasticsearchVO message, long timestamp) throws IOException {
        Article article = mapper.selectById(Long.parseLong(message.getId()));
        if (article == null) {
            return;
        }
        long authorId = article.getAuthorId();
        if (!Long.toString(authorId).equals(message.getAuthorId())) {
            throw new IllegalArgumentException("发布消息作者与文章不匹配");
        }
        long score = message.getPublishedAt() == null ? timestamp : Instant.parse(message.getPublishedAt()).toEpochMilli();
        push(authorId, article.getId(), score);
        searchIndex.indexArticle(message);
        Long count = users.getArticleCount(authorId);
        if (count == null || count < 0) {
            throw new IllegalStateException("作者文章数无效 authorId=" + authorId);
        }
        searchIndex.updateAuthorArticleCount(message.getAuthorId(), count);
    }

    private void push(long authorId, long articleId, long score) {
        byte[] member = Long.toString(articleId).getBytes(StandardCharsets.UTF_8);
        long cursor = 0;
        while (true) {
            ArticleAudiencePage page = users.getAudience(authorId, cursor);
            if (page == null || page.getVerified() == null || page.getFollowers() == null) {
                throw new IllegalStateException("用户服务未返回完整的粉丝信息");
            }
            if (page.getVerified()) {
                // 固定宽度确保同毫秒时 Redis 的字典序与数字 ID 顺序一致。
                String id = String.format(Locale.ROOT, "%019d", articleId);
                redis.opsForZSet().add(RedisKeyConstant.VERIFIED_AUTHOR_ARTICLES_KEY + authorId, id, score);
                return;
            }
            List<Long> recipients = new ArrayList<>();
            for (ArticleAudiencePage.Follower follower : page.getFollowers()) {
                if (follower == null || follower.getId() == null) {
                    throw new IllegalStateException("粉丝关系数据不完整");
                }
                recipients.add(follower.getId());
            }
            if (!recipients.isEmpty()) {
                updateInboxes(recipients, member, score);
            }
            if (page.getNextCursor() == null) return;
            if (page.getNextCursor() <= cursor) throw new IllegalStateException("粉丝分页游标无效");
            cursor = page.getNextCursor();
        }
    }

    private void updateInboxes(List<Long> recipients, byte[] member, long score) {
        byte[] timestamp = Long.toString(score).getBytes(StandardCharsets.UTF_8);
        redis.executePipelined((RedisCallback<Object>) connection -> {
            for (Long recipient : recipients) {
                byte[] key = (RedisKeyConstant.USER_FOLLOW_ARTICLE_KEY + recipient).getBytes(StandardCharsets.UTF_8);
                connection.eval(ADD_TO_INBOX, ReturnType.INTEGER, 1, key, timestamp, member);
            }
            return null;
        });
    }

    public void syncLikeCount(long articleId) throws IOException {
        Long count = stats.selectLikeCount(articleId);
        if (count == null && mapper.selectById(articleId) == null) return;
        if (count == null || count < 0) {
            throw new IllegalStateException("文章点赞数无效 articleId=" + articleId);
        }
        searchIndex.updateLikeCount(Long.toString(articleId), count);
    }

    public void syncFavoriteCount(long articleId) throws IOException {
        Long count = stats.selectFavoriteCount(articleId);
        if (count == null && mapper.selectById(articleId) == null) return;
        if (count == null || count < 0) {
            throw new IllegalStateException("文章收藏数无效 articleId=" + articleId);
        }
        searchIndex.updateFavoriteCount(Long.toString(articleId), count);
    }

    public void syncDelete (ArticleDeleteVO articleDeleteVO) {
        try {
            searchIndex.deleteArticle(articleDeleteVO.getArticleId());
            String authorId = articleDeleteVO.getAuthorId();
            Long count = users.getArticleCount(Long.parseLong(authorId));
            if (count == null || count < 0) {
                throw new IllegalStateException("作者文章数无效 authorId=" + authorId);
            }
            searchIndex.updateAuthorArticleCount(authorId, count);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        if (articleDeleteVO.getIsVerified()) {
            String id = String.format(Locale.ROOT, "%019d", Long.parseLong(articleDeleteVO.getArticleId()));
            redis.opsForZSet().remove(RedisKeyConstant.VERIFIED_AUTHOR_ARTICLES_KEY + articleDeleteVO.getAuthorId(), id);
        } else {
            Result<List<Long>> result = users.getFollowers(Long.valueOf(articleDeleteVO.getAuthorId()));
            List<Long> followers = result.getData();
            if (followers != null && !followers.isEmpty()) {
                redis.executePipelined((RedisCallback<Object>) connection -> {
                    for (Long follower : followers) {
                        byte[] key = (RedisKeyConstant.USER_FOLLOW_ARTICLE_KEY + follower).getBytes(StandardCharsets.UTF_8);
                        connection.zRem(key, articleDeleteVO.getArticleId().getBytes(StandardCharsets.UTF_8));
                    }
                    return null;
                });
            }
        }
    }
}
