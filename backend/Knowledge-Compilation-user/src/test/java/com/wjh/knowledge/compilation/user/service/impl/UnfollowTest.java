package com.wjh.knowledge.compilation.user.service.impl;

import com.alibaba.fastjson.JSON;
import com.wjh.knowledge.compilation.user.client.ArticleClient;
import com.wjh.knowledge.compilation.user.constant.KafkaConstant;
import com.wjh.knowledge.compilation.user.context.UserContext;
import com.wjh.knowledge.compilation.user.dto.UserContextDTO;
import com.wjh.knowledge.compilation.user.entity.ActivityEvent;
import com.wjh.knowledge.compilation.user.entity.UserAccount;
import com.wjh.knowledge.compilation.user.entity.UserStats;
import com.wjh.knowledge.compilation.user.listener.UserListenerService;
import com.wjh.knowledge.compilation.user.mapper.ActivityEventMapper;
import com.wjh.knowledge.compilation.user.mapper.UserAccountMapper;
import com.wjh.knowledge.compilation.user.mapper.UserFollowMapper;
import com.wjh.knowledge.compilation.user.mapper.UserStatsMapper;
import com.wjh.knowledge.compilation.user.result.Result;
import com.wjh.knowledge.compilation.user.vo.FollowResponseVO;
import com.wjh.knowledge.compilation.user.vo.client.ArticleVO;
import com.wjh.knowledge.compilation.user.vo.kafka.UserFollowVO;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.test.util.ReflectionTestUtils;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.concurrent.SettableListenableFuture;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class UnfollowTest {
    @Mock private UserFollowMapper follows;
    @Mock private ActivityEventMapper activities;
    @Mock private UserAccountMapper accounts;
    @Mock private UserStatsMapper stats;
    @Mock private KafkaTemplate<String, String> kafka;
    @Mock private ArticleClient articles;
    @Mock private StringRedisTemplate redis;
    @Mock private SetOperations<String, String> sets;
    @Mock private ZSetOperations<String, String> inbox;
    @InjectMocks private UserServiceImpl service;
    private final UserAccount author = new UserAccount();
    private final ArticleVO article = ArticleVO.builder().articleId("81")
            .publishTime(LocalDateTime.of(2026, 12, 20, 8, 10)).build();

    @Before
    public void setup() throws Exception {
        MockitoAnnotations.initMocks(this);
        service = spy(service);
        doNothing().when(service).syncFollowerCount(anyLong(), anyLong());
        UserContextDTO viewer = new UserContextDTO();
        viewer.setId(1L);
        UserContext.setUserContext(viewer);
        TransactionSynchronizationManager.initSynchronization();
        UserStats target = new UserStats();
        target.setFollowerCount(3L);
        when(stats.selectById(2L)).thenReturn(target);
        when(stats.changeFollowerCount(eq(2L), anyInt())).thenReturn(1);
        when(stats.changeFollowingCount(eq(1L), anyInt())).thenReturn(1);
        when(accounts.selectById(2L)).thenReturn(author);
        when(accounts.selectOne(any())).thenReturn(author);
        when(accounts.selectCount(any())).thenReturn(1);
        when(kafka.send(anyString(), anyString(), anyString())).thenReturn(new SettableListenableFuture<>());
        when(redis.opsForSet()).thenReturn(sets);
        when(redis.opsForZSet()).thenReturn(inbox);
    }

    @After
    public void cleanup() {
        TransactionSynchronizationManager.clearSynchronization();
        UserContext.removeUserContext();
    }

    private UserFollowVO message(String type) {
        return UserFollowVO.builder().type(type).followerId("1").followeeId("2").build();
    }

    private void verifyCommittedMessage(String type) {
        verifyZeroInteractions(kafka);
        TransactionSynchronizationManager.getSynchronizations().forEach(callback -> callback.afterCommit());
        verify(kafka).send(KafkaConstant.USER_FOLLOW_TOPIC_NAME, "2", JSON.toJSONString(message(type)));
    }

    @Test
    public void followWritesActivityAndSendsOnlyAfterCommit() {
        assertEquals(Long.valueOf(3L), service.follow(2L).getFollowerCount());
        ArgumentCaptor<ActivityEvent> activity = ArgumentCaptor.forClass(ActivityEvent.class);
        verify(activities).insert(activity.capture());
        assertEquals(Integer.valueOf(7), activity.getValue().getActionType());
        assertEquals(Integer.valueOf(3), activity.getValue().getTargetType());
        assertEquals(Long.valueOf(1L), activity.getValue().getActorUserId());
        assertEquals(Long.valueOf(2L), activity.getValue().getTargetId());
        verifyCommittedMessage("1");
    }

    @Test
    public void repeatedUnfollowDecrementsOnceAndPreservesReverseFollow() {
        when(follows.delete(any())).thenReturn(1, 0);
        when(follows.selectCount(any())).thenReturn(1);
        FollowResponseVO result = service.unfollow(2L);
        assertEquals("FOLLOWER", result.getRelationship());
        assertEquals(Long.valueOf(3L), result.getFollowerCount());
        service.unfollow(2L);
        verify(stats).changeFollowerCount(2L, -1);
        verify(stats).changeFollowingCount(1L, -1);
        verify(activities).delete(any());
        verifyCommittedMessage("0");
    }

    @Test
    public void duplicateOrLateMessagesWriteCurrentCountAndSameFeedMember() throws Exception {
        when(follows.selectCount(any())).thenReturn(1);
        when(articles.getArticleIdsByUserId("2", 500, null, false))
                .thenReturn(Result.success(Collections.singletonList(article), "ok"));
        service.sync(message("1"));
        service.sync(message("0"));
        verify(service, times(2)).syncFollowerCount(2L, 3L);
        verify(sets, times(2)).add("user:follow:1", "2");
        verify(sets, never()).remove(anyString(), any());
        long score = article.getPublishTime().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        verify(redis, times(2)).execute(any(RedisScript.class), eq(Collections.singletonList("user:follow:article:1")),
                eq(Long.toString(score)), eq("81"));
        verifyZeroInteractions(activities);
    }

    @Test
    public void backfillContinuesPastInboxCapacity() throws Exception {
        when(follows.selectCount(any())).thenReturn(1);
        when(articles.getArticleIdsByUserId("2", 500, null, false))
                .thenReturn(Result.success(Collections.nCopies(500, article), "ok"));
        ArticleVO olderId = ArticleVO.builder().articleId("60").publishTime(article.getPublishTime()).build();
        when(articles.getArticleIdsByUserId("2", 500, 81L, false))
                .thenReturn(Result.success(Collections.nCopies(500, olderId), "ok"));
        ArticleVO newest = ArticleVO.builder().articleId("1").publishTime(article.getPublishTime().plusDays(1)).build();
        when(articles.getArticleIdsByUserId("2", 500, 60L, false))
                .thenReturn(Result.success(Collections.singletonList(newest), "ok"));
        service.sync(message("1"));
        verify(redis).execute(any(RedisScript.class), eq(Collections.singletonList("user:follow:article:1")),
                eq(Long.toString(newest.getPublishTime().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())), eq("1"));
    }

    @Test
    public void staleFollowCleansAllBatchesAfterUnfollow() throws Exception {
        when(articles.getArticleIdsByUserId("2", 500, null, false))
                .thenReturn(Result.success(Collections.nCopies(500, article), "ok"));
        when(articles.getArticleIdsByUserId("2", 500, 81L, false))
                .thenReturn(Result.success(Collections.singletonList(ArticleVO.builder().articleId("80").build()), "ok"));
        service.sync(message("1"));
        verify(sets).remove("user:follow:1", "2");
        verify(inbox).remove("user:follow:article:1", "80");
        verifyZeroInteractions(activities);
    }

    @Test
    public void verifiedAuthorNeverBackfillsOrChecksReverseFollow() throws Exception {
        author.setIsVerified(1);
        when(follows.selectCount(any())).thenReturn(1);
        service.sync(message("1"));
        verify(follows).selectCount(any());
        verify(sets).add("user:follow:1", "2");
        verifyZeroInteractions(articles, inbox);
        verify(redis, never()).execute(any(RedisScript.class), anyList(), any());
    }

    @Test
    public void listenerRetriesWithoutEventIdAndAcknowledgesAfterSuccess() throws Exception {
        UserListenerService listener = new UserListenerService();
        ReflectionTestUtils.setField(listener, "userService", service);
        Acknowledgment ack = mock(Acknowledgment.class);
        ConsumerRecord<String, String> record = new ConsumerRecord<>(KafkaConstant.USER_FOLLOW_TOPIC_NAME,
                0, 1L, "2", JSON.toJSONString(message("0")));
        when(articles.getArticleIdsByUserId("2", 500, null, false))
                .thenReturn(Result.error("failed"))
                .thenReturn(Result.success(Collections.emptyList(), "ok"));
        try {
            listener.listenUserFollow(record, ack);
            fail("文章查询失败时应交还 Kafka 重试");
        } catch (IllegalStateException expected) {
            verifyZeroInteractions(ack);
        }
        listener.listenUserFollow(record, ack);
        verify(ack).acknowledge();
        verify(service, times(2)).syncFollowerCount(2L, 3L);
    }

    @Test
    public void unfollowOnlyCleansViewersInbox() throws Exception {
        author.setIsVerified(1);
        when(articles.getArticleIdsByUserId(anyString(), eq(500), isNull(), eq(false)))
                .thenReturn(Result.success(Collections.singletonList(article), "ok"));
        service.sync(message("0"));
        verify(inbox).remove("user:follow:article:1", "81");
        verifyNoMoreInteractions(inbox);
        verify(follows).selectCount(any());
        verify(sets, never()).remove("user:follow:2", "1");
    }
}
