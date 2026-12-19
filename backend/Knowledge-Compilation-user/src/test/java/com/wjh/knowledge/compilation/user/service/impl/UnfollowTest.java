package com.wjh.knowledge.compilation.user.service.impl;

import com.wjh.knowledge.compilation.user.constant.RedisKeyConstant;
import com.wjh.knowledge.compilation.user.context.UserContext;
import com.wjh.knowledge.compilation.user.dto.UserContextDTO;
import com.wjh.knowledge.compilation.user.entity.UserFollow;
import com.wjh.knowledge.compilation.user.entity.UserFollowEvent;
import com.wjh.knowledge.compilation.user.entity.UserAccount;
import com.wjh.knowledge.compilation.user.mapper.UserAccountMapper;
import com.wjh.knowledge.compilation.user.mapper.UserFollowEventMapper;
import com.wjh.knowledge.compilation.user.entity.UserStats;
import com.wjh.knowledge.compilation.user.mapper.UserFollowMapper;
import com.wjh.knowledge.compilation.user.mapper.UserStatsMapper;
import com.wjh.knowledge.compilation.user.vo.FollowResponseVO;
import com.wjh.knowledge.compilation.user.vo.kafka.UserFollowVO;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.transaction.support.TransactionSynchronization;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.*;

public class UnfollowTest {
    @Mock private UserFollowMapper follows;
    @Mock private UserFollowEventMapper eventRows;
    @Mock private UserAccountMapper accounts;
    @Mock private UserStatsMapper stats;
    @Mock private ApplicationEventPublisher events;
    @Mock private StringRedisTemplate redis;
    @Mock private SetOperations<String, String> sets;
    @InjectMocks private UserServiceImpl service;

    @Before
    public void setup() {
        MockitoAnnotations.initMocks(this);
        UserContextDTO viewer = new UserContextDTO();
        viewer.setId(1L);
        UserContext.setUserContext(viewer);
        TransactionSynchronizationManager.initSynchronization();
        UserStats target = new UserStats();
        target.setFollowerCount(3L);
        when(stats.selectById(2L)).thenReturn(target);
        when(eventRows.insert(any(UserFollowEvent.class))).thenAnswer(invocation -> {
            UserFollowEvent event = invocation.getArgument(0);
            assertEquals(Integer.valueOf(UserFollowEvent.PENDING), event.getStatus());
            event.setId(42L);
            return 1;
        });
        when(follows.deleteById(9L)).thenReturn(1);
        when(stats.changeFollowerCount(2L, -1)).thenReturn(1);
        when(stats.changeFollowingCount(1L, -1)).thenReturn(1);
        when(redis.opsForSet()).thenReturn(sets);
        when(redis.execute(any(RedisScript.class), anyList(), eq("2"))).thenReturn(1L);
    }

    @After
    public void cleanup() {
        TransactionSynchronizationManager.clearSynchronization();
        UserContext.removeUserContext();
    }

    @Test
    public void followPublishesGeneratedEventId() {
        when(accounts.selectOne(any())).thenReturn(mock(UserAccount.class));
        when(stats.changeFollowerCount(2L, 1)).thenReturn(1);
        when(stats.changeFollowingCount(1L, 1)).thenReturn(1);
        service.follow(2L);
        ArgumentCaptor<UserFollowVO> event = ArgumentCaptor.forClass(UserFollowVO.class);
        InOrder order = inOrder(eventRows, events);
        order.verify(eventRows).insert(argThat(row -> row.getType() == 1));
        order.verify(events).publishEvent(event.capture());
        assertEquals("1", event.getValue().getType());
        assertEquals(Long.valueOf(42L), event.getValue().getEventId());
    }

    @Test
    public void mutualFollowSchedulesOneDecrement() {
        when(follows.selectOne(any())).thenReturn(UserFollow.builder().id(9L).build());
        when(follows.selectList(any())).thenReturn(Collections.singletonList(UserFollow.builder().followerId(2L).build()));
        FollowResponseVO result = service.unfollow(2L);
        assertEquals("FOLLOWER", result.getRelationship());
        assertEquals(Long.valueOf(3L), result.getFollowerCount());
        verify(eventRows).insert(argThat(row -> row.getType() == 0));
        ArgumentCaptor<UserFollowVO> event = ArgumentCaptor.forClass(UserFollowVO.class);
        verify(events).publishEvent(event.capture());
        assertEquals("0", event.getValue().getType());
        assertEquals(Long.valueOf(42L), event.getValue().getEventId());
        InOrder order = inOrder(redis, follows);
        order.verify(redis).execute(any(RedisScript.class), eq(Collections.singletonList(RedisKeyConstant.USER_FOLLOW_KEY + "1")), eq("2"));
        order.verify(follows).selectOne(any());
        TransactionSynchronizationManager.getSynchronizations().forEach(callback ->
                callback.afterCompletion(TransactionSynchronization.STATUS_COMMITTED));
        verifyZeroInteractions(sets);
    }

    @Test
    public void rollbackRestoresRemovedMember() {
        when(follows.selectOne(any())).thenReturn(UserFollow.builder().id(9L).build());
        service.unfollow(2L);
        TransactionSynchronizationManager.getSynchronizations().forEach(callback ->
                callback.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        verify(sets).add(RedisKeyConstant.USER_FOLLOW_KEY + "1", "2");
    }

    @Test
    public void pendingFollowAndRepeatedDeleteOnlyChangeCountsOnce() {
        when(redis.execute(any(RedisScript.class), anyList(), eq("2"))).thenReturn(0L);
        when(follows.selectOne(any())).thenReturn(UserFollow.builder().id(9L).build())
                .thenReturn(null);
        assertEquals("NOT_FOLLOWING", service.unfollow(2L).getRelationship());
        assertEquals("NOT_FOLLOWING", service.unfollow(2L).getRelationship());
        verify(follows).deleteById(9L);
        verify(stats).changeFollowerCount(2L, -1);
        verify(stats).changeFollowingCount(1L, -1);
        verify(eventRows).insert(any(UserFollowEvent.class));
        verify(events).publishEvent(any(UserFollowVO.class));
    }

    @Test
    public void repeatedUnfollowMessageSkipsEs() throws Exception {
        UserFollowVO event = UserFollowVO.builder().type("0").eventId(42L).followerId("1").followeeId("2").build();
        service.sync(event);
        verify(eventRows).update(isNull(), any());
    }
}
