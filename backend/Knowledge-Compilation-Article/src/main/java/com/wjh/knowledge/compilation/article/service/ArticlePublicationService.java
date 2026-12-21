package com.wjh.knowledge.compilation.article.service;

import com.wjh.knowledge.compilation.article.client.UserAudienceClient;
import com.wjh.knowledge.compilation.article.constant.RedisKeyConstant;
import com.wjh.knowledge.compilation.article.dto.ArticleAudiencePage;
import com.wjh.knowledge.compilation.article.entity.Article;
import com.wjh.knowledge.compilation.article.mapper.ArticleMapper;
import com.wjh.knowledge.compilation.article.vo.kafka.ArticleToElasticsearchVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class ArticlePublicationService {
    private final ArticleMapper mapper;
    private final UserAudienceClient users;
    private final StringRedisTemplate redis;
    private final ArticleSearchIndex searchIndex;

    @Transactional(rollbackFor = Exception.class)
    public void process(ArticleToElasticsearchVO message, long timestamp) throws IOException {
        Article article = mapper.lockPublication(Long.parseLong(message.getId()));
        if (article == null || Integer.valueOf(1).equals(article.getStatus())) {
            return;
        }
        long authorId = article.getAuthorId();
        if (!Long.toString(authorId).equals(message.getAuthorId())) {
            throw new IllegalArgumentException("发布消息作者与文章不匹配");
        }
        long score = message.getPublishedAt() == null ? timestamp : Instant.parse(message.getPublishedAt()).toEpochMilli();
        byte[] member = article.getId().toString().getBytes(StandardCharsets.UTF_8);
        List<List<Long>> deliveries = new ArrayList<>();
        try {
            push(authorId, member, score, deliveries);
            searchIndex.indexArticle(message);
            searchIndex.incrementAuthorArticleCount(message.getAuthorId());
            if (mapper.markProcessed(article.getId()) != 1) {
                throw new IllegalStateException("文章消费状态更新失败 articleId=" + article.getId());
            }
        } catch (IOException | RuntimeException failure) {
            // 在释放文章行锁前按实际投递名单撤回，防止删掉并发重试的推送。
            for (List<Long> recipients : deliveries) {
                try {
                    updateInboxes(recipients, member, null);
                } catch (RuntimeException cleanupError) {
                    log.error("撤回文章推送失败 articleId={}", article.getId(), cleanupError);
                    failure.addSuppressed(cleanupError);
                }
            }
            throw failure;
        }
    }

    private void push(long authorId, byte[] member, long score, List<List<Long>> deliveries) {
        long cursor = 0;
        Boolean verified = null;
        while (true) {
            ArticleAudiencePage page = users.getAudience(authorId, cursor);
            if (page == null || page.getVerified() == null || page.getFollowers() == null) {
                throw new IllegalStateException("用户服务未返回完整的粉丝信息");
            }
            // 消费线程没有请求上下文。一次推送使用第一页返回的作者认证状态。
            if (verified == null) verified = page.getVerified();
            List<Long> recipients = new ArrayList<>();
            for (ArticleAudiencePage.Follower follower : page.getFollowers()) {
                if (follower.getId() == null || follower.getMutual() == null) {
                    throw new IllegalStateException("粉丝关系数据不完整");
                }
                if (!verified || follower.getMutual()) recipients.add(follower.getId());
            }
            if (!recipients.isEmpty()) {
                deliveries.add(recipients);
                updateInboxes(recipients, member, score);
            }
            if (page.getNextCursor() == null) return;
            if (page.getNextCursor() <= cursor) throw new IllegalStateException("粉丝分页游标无效");
            cursor = page.getNextCursor();
        }
    }

    private void updateInboxes(List<Long> recipients, byte[] member, Long score) {
        redis.executePipelined((RedisCallback<Object>) connection -> {
            for (Long recipient : recipients) {
                byte[] key = (RedisKeyConstant.USER_FOLLOW_ARTICLE_KEY + recipient).getBytes(StandardCharsets.UTF_8);
                if (score == null) {
                    connection.zRem(key, member);
                } else {
                    connection.zAdd(key, score, member);
                }
            }
            return null;
        });
    }
}
