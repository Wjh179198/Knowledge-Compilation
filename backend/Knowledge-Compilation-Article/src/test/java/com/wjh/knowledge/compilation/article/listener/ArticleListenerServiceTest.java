package com.wjh.knowledge.compilation.article.listener;

import com.wjh.knowledge.compilation.article.client.UserAudienceClient;
import com.wjh.knowledge.compilation.article.dto.ArticleAudiencePage;
import com.wjh.knowledge.compilation.article.entity.Article;
import com.wjh.knowledge.compilation.article.mapper.ArticleMapper;
import com.wjh.knowledge.compilation.article.service.ArticlePublicationService;
import com.wjh.knowledge.compilation.article.service.ArticleSearchIndex;
import com.wjh.knowledge.compilation.article.vo.kafka.ArticleToElasticsearchVO;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.Test;
import org.mockito.InOrder;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.support.Acknowledgment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.Assert.fail;
import static org.mockito.Mockito.*;

public class ArticleListenerServiceTest {
    private final ArticleMapper mapper = mock(ArticleMapper.class);
    private final UserAudienceClient users = mock(UserAudienceClient.class);
    private final ArticleSearchIndex index = mock(ArticleSearchIndex.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final RedisConnection connection = mock(RedisConnection.class);
    private final Acknowledgment ack = mock(Acknowledgment.class);
    private final ArticleListenerService listener = new ArticleListenerService(
            new ArticlePublicationService(mapper, users, redis, index));
    private final ConsumerRecord<String, String> record = new ConsumerRecord<>("article_publish_topic", 0, 1L, "7",
            "{\"id\":\"42\",\"authorId\":\"7\",\"publishedAt\":\"1970-01-01T00:00:01Z\"}");
    private final byte[] member = "42".getBytes(StandardCharsets.UTF_8);

    private void prepare() {
        when(mapper.lockPublication(42)).thenReturn(Article.builder().id(42L).authorId(7L).status(0).build());
        when(mapper.markProcessed(42)).thenReturn(1);
        when(redis.executePipelined(any(RedisCallback.class))).thenAnswer(call -> {
            RedisCallback<?> callback = call.getArgument(0);
            callback.doInRedis(connection);
            return null;
        });
    }

    private ArticleAudiencePage.Follower follower(long id, boolean mutual) {
        ArticleAudiencePage.Follower row = new ArticleAudiencePage.Follower();
        row.setId(id);
        row.setMutual(mutual);
        return row;
    }

    private ArticleAudiencePage page(boolean verified, Long next, ArticleAudiencePage.Follower... rows) {
        ArticleAudiencePage page = new ArticleAudiencePage();
        page.setVerified(verified);
        page.setFollowers(Arrays.asList(rows));
        page.setNextCursor(next);
        return page;
    }

    private byte[] key(long follower) {
        return ("user:follow:article:" + follower).getBytes(StandardCharsets.UTF_8);
    }

    @Test
    public void missingAndProcessedArticlesSkipAllSideEffects() throws IOException {
        when(mapper.lockPublication(42)).thenReturn(null, Article.builder().status(1).build());
        listener.listenArticlePublish(record, ack);
        listener.listenArticlePublish(record, ack);
        verify(mapper, times(2)).lockPublication(42);
        verifyNoMoreInteractions(mapper);
        verifyZeroInteractions(users, redis, index);
        verify(ack, times(2)).acknowledge();
    }

    @Test
    public void normalAuthorPushesToAllFollowersAndAcknowledgesLast() throws IOException {
        prepare();
        when(users.getAudience(7, 0)).thenReturn(page(false, null, follower(2, false), follower(3, true)));
        listener.listenArticlePublish(record, ack);
        verify(connection).zAdd(key(2), 1000d, member);
        verify(connection).zAdd(key(3), 1000d, member);
        verifyNoMoreInteractions(connection);
        InOrder order = inOrder(mapper, index, ack);
        order.verify(index).indexArticle(any(ArticleToElasticsearchVO.class));
        order.verify(index).incrementAuthorArticleCount("7");
        verify(users, never()).incrementArticleCount(anyLong());
        order.verify(mapper).markProcessed(42);
        order.verify(ack).acknowledge();
    }

    @Test
    public void verifiedAuthorRetractsOnlyMutualFollowersAcrossPagesOnUserIndexFailure() throws IOException {
        prepare();
        when(users.getAudience(7, 0)).thenReturn(page(true, 3L, follower(2, false), follower(3, true)));
        when(users.getAudience(7, 3)).thenReturn(page(true, null, follower(5, true)));
        doThrow(new IOException("ES unavailable")).when(index).incrementAuthorArticleCount("7");
        expectFailure();
        for (long id : new long[]{3, 5}) {
            verify(connection).zAdd(key(id), 1000d, member);
            verify(connection).zRem(key(id), member);
        }
        verifyNoMoreInteractions(connection);
    }

    @Test
    public void articleIndexFailureRetractsAndAllowsRetry() throws IOException {
        prepare();
        when(users.getAudience(7, 0)).thenReturn(page(false, null, follower(2, false)));
        doThrow(new IOException("ES unavailable")).doNothing().when(index).indexArticle(any());
        expectFailure();
        verify(connection).zRem(key(2), member);
        listener.listenArticlePublish(record, ack);
        verify(connection, times(2)).zAdd(key(2), 1000d, member);
        verify(mapper).markProcessed(42);
        verify(ack).acknowledge();
    }

    private void expectFailure() throws IOException {
        try {
            listener.listenArticlePublish(record, ack);
            fail("expected failure");
        } catch (IOException expected) {
            verify(ack, never()).acknowledge();
            verify(mapper, never()).markProcessed(42);
        }
    }
}
