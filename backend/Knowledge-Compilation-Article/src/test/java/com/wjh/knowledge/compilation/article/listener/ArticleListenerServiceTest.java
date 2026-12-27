package com.wjh.knowledge.compilation.article.listener;

import com.wjh.knowledge.compilation.article.client.UserAudienceClient;
import com.wjh.knowledge.compilation.article.dto.ArticleAudiencePage;
import com.wjh.knowledge.compilation.article.entity.Article;
import com.wjh.knowledge.compilation.article.mapper.ArticleMapper;
import com.wjh.knowledge.compilation.article.mapper.ArticleStatsMapper;
import com.wjh.knowledge.compilation.article.service.ArticlePublicationService;
import com.wjh.knowledge.compilation.article.service.ArticleSearchIndex;
import com.wjh.knowledge.compilation.article.vo.kafka.ArticleToElasticsearchVO;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.Test;
import org.mockito.InOrder;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.ReturnType;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.support.Acknowledgment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.Assert.fail;
import static org.mockito.Mockito.*;

public class ArticleListenerServiceTest {
    private final ArticleMapper mapper = mock(ArticleMapper.class);
    private final ArticleStatsMapper stats = mock(ArticleStatsMapper.class);
    private final UserAudienceClient users = mock(UserAudienceClient.class);
    private final ArticleSearchIndex index = mock(ArticleSearchIndex.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ZSetOperations<String, String> articles = mock(ZSetOperations.class);
    private final RedisConnection connection = mock(RedisConnection.class);
    private final Acknowledgment ack = mock(Acknowledgment.class);
    private final ArticleListenerService listener = new ArticleListenerService(
            new ArticlePublicationService(mapper, users, redis, index, stats));
    private final ConsumerRecord<String, String> comment =
            new ConsumerRecord<>("comment_publish_topic", 0, 2L, "42", "301");
    private final ConsumerRecord<String, String> record = new ConsumerRecord<>("article_publish_topic", 0, 1L, "7",
            "{\"id\":\"42\",\"authorId\":\"7\",\"publishedAt\":\"1970-01-01T00:00:01Z\"}");
    private final byte[] member = "42".getBytes(StandardCharsets.UTF_8);

    @Test
    public void replayedCommentsReadLatestArticleCountBeforeAck() throws IOException {
        when(stats.selectCommentCount(42L)).thenReturn(8L, 8L, 12L);
        InOrder order = inOrder(stats, index, ack);
        for (long count : new long[]{8, 8, 12}) {
            listener.listenCommentPublish(comment, ack);
            order.verify(stats).selectCommentCount(42L);
            order.verify(index).updateCommentCount("42", count);
            order.verify(ack).acknowledge();
        }
    }

    @Test
    public void commentIndexFailureLeavesRecordUnacknowledged() throws IOException {
        when(stats.selectCommentCount(42L)).thenReturn(0L);
        doThrow(new IOException("ES unavailable")).when(index).updateCommentCount("42", 0L);
        try {
            listener.listenCommentPublish(comment, ack);
            fail("Expected ES failure");
        } catch (IOException expected) {
            verifyZeroInteractions(ack);
        }
    }

    @Test
    public void deletedArticleSkipsCommentUpdate() throws IOException {
        when(stats.selectCommentCount(42L)).thenReturn(null);
        listener.listenCommentPublish(comment, ack);
        verify(mapper).selectById(42L);
        verifyZeroInteractions(index);
        verify(ack).acknowledge();
    }

    @Test
    public void missingStatisticsForExistingArticleDoesNotOverwriteEs() throws IOException {
        when(stats.selectCommentCount(42L)).thenReturn(null);
        when(mapper.selectById(42L)).thenReturn(Article.builder().id(42L).build());
        try {
            listener.listenCommentPublish(comment, ack);
            fail("Expected missing statistics");
        } catch (IllegalStateException expected) {
            verifyZeroInteractions(index, ack);
        }
    }

    private void prepare() {
        when(mapper.selectById(42L)).thenReturn(Article.builder().id(42L).authorId(7L).build());
        when(users.getArticleCount(7L)).thenReturn(9L);
        when(redis.opsForZSet()).thenReturn(articles);
        when(redis.executePipelined(any(RedisCallback.class))).thenAnswer(call -> {
            RedisCallback<?> callback = call.getArgument(0);
            callback.doInRedis(connection);
            return null;
        });
    }

    private ArticleAudiencePage.Follower follower(long id) {
        ArticleAudiencePage.Follower row = new ArticleAudiencePage.Follower();
        row.setId(id);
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

    private void verifyDelivery(long follower, int deliveries) {
        verify(connection, times(deliveries)).eval(argThat(script ->
                new String(script, StandardCharsets.UTF_8).contains("ZREMRANGEBYRANK")),
                eq(ReturnType.INTEGER), eq(1), eq(key(follower)), eq("1000".getBytes(StandardCharsets.UTF_8)), eq(member));
    }

    @Test
    public void missingArticleSkipsAllSideEffects() throws IOException {
        listener.listenArticlePublish(record, ack);
        verify(mapper).selectById(42L);
        verifyZeroInteractions(users, redis, index);
        verify(ack).acknowledge();
    }

    @Test
    public void replayReadsCurrentCountWithoutIncrementing() throws IOException {
        prepare();
        when(users.getAudience(7, 0)).thenReturn(page(true, null));
        when(users.getArticleCount(7L)).thenReturn(9L, 9L, 10L);
        for (int i = 0; i < 3; i++) {
            listener.listenArticlePublish(record, ack);
        }
        verify(articles, times(3)).add("article:verified:7", "0000000000000000042", 1000d);
        verify(index, times(2)).updateAuthorArticleCount("7", 9L);
        verify(index).updateAuthorArticleCount("7", 10L);
        verify(users, never()).incrementArticleCount(anyLong());
        verify(ack, times(3)).acknowledge();
    }

    @Test
    public void normalAuthorPushesToAllFollowersAndAcknowledgesLast() throws IOException {
        prepare();
        when(users.getAudience(7, 0)).thenReturn(page(false, null, follower(2), follower(3)));
        listener.listenArticlePublish(record, ack);
        verifyDelivery(2, 1);
        verifyDelivery(3, 1);
        verifyNoMoreInteractions(connection);
        InOrder order = inOrder(mapper, index, ack);
        order.verify(index).indexArticle(any(ArticleToElasticsearchVO.class));
        order.verify(index).updateAuthorArticleCount("7", 9L);
        verify(users, never()).incrementArticleCount(anyLong());
        order.verify(ack).acknowledge();
    }

    @Test
    public void verifiedAuthorSkipsFanoutButStillIndexesAndAcknowledges() throws IOException {
        prepare();
        when(users.getAudience(7, 0)).thenReturn(page(true, 3L, follower(2), follower(3)));
        listener.listenArticlePublish(record, ack);
        verify(users).getAudience(7, 0);
        verify(users).getArticleCount(7L);
        verifyNoMoreInteractions(users);
        verify(articles).add("article:verified:7", "0000000000000000042", 1000d);
        verifyZeroInteractions(connection);
        verify(index).indexArticle(any());
        verify(index).updateAuthorArticleCount("7", 9L);
        verify(ack).acknowledge();
    }

    @Test
    public void normalAuthorKeepsAllPagesOnUserIndexFailure() throws IOException {
        prepare();
        when(users.getAudience(7, 0)).thenReturn(page(false, 3L, follower(2), follower(3)));
        when(users.getAudience(7, 3)).thenReturn(page(false, null, follower(5)));
        doThrow(new IOException("ES unavailable")).when(index).updateAuthorArticleCount("7", 9L);
        expectFailure();
        for (long id : new long[]{2, 3, 5}) {
            verifyDelivery(id, 1);
        }
        verifyNoMoreInteractions(connection);
    }

    @Test
    public void articleIndexFailureAllowsRetryWithoutRollback() throws IOException {
        prepare();
        when(users.getAudience(7, 0)).thenReturn(page(false, null, follower(2)));
        doThrow(new IOException("ES unavailable")).doNothing().when(index).indexArticle(any());
        expectFailure();
        listener.listenArticlePublish(record, ack);
        verifyDelivery(2, 2);
        verifyNoMoreInteractions(connection);
        verify(index).updateAuthorArticleCount("7", 9L);
        verify(ack).acknowledge();
    }

    private void expectFailure() throws IOException {
        try {
            listener.listenArticlePublish(record, ack);
            fail("expected failure");
        } catch (IOException expected) {
            verify(ack, never()).acknowledge();
        }
    }
}
