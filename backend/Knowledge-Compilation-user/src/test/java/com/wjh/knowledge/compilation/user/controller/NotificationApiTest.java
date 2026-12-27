package com.wjh.knowledge.compilation.user.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wjh.knowledge.compilation.user.entity.ActivityEvent;
import com.wjh.knowledge.compilation.user.entity.Notification;
import com.wjh.knowledge.compilation.user.entity.UserAccount;
import com.wjh.knowledge.compilation.user.context.UserContext;
import com.wjh.knowledge.compilation.user.dto.UserContextDTO;
import com.wjh.knowledge.compilation.user.interceptor.UserLoginInterceptor;
import com.wjh.knowledge.compilation.user.mapper.ActivityEventMapper;
import com.wjh.knowledge.compilation.user.mapper.NotificationMapper;
import com.wjh.knowledge.compilation.user.mapper.UserAccountMapper;
import com.wjh.knowledge.compilation.user.service.NotificationStreamService;
import com.wjh.knowledge.compilation.user.service.impl.UserServiceImpl;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.Before;
import org.junit.Test;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

public class NotificationApiTest {
    private static final String URL = "/knowledge/compilation/user/notifications";
    private static final String KEY = "user:notification:7";
    private final NotificationMapper mapper = mock(NotificationMapper.class);
    private final ActivityEventMapper events = mock(ActivityEventMapper.class);
    private final UserAccountMapper users = mock(UserAccountMapper.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final SetOperations<String, String> sets = mock(SetOperations.class);
    private final NotificationStreamService streams = mock(NotificationStreamService.class);
    private final UserServiceImpl service = new UserServiceImpl();
    private MockMvc mvc;

    @Before
    public void setup() {
        ReflectionTestUtils.setField(service, "notificationMapper", mapper);
        ReflectionTestUtils.setField(service, "activityEventMapper", events);
        ReflectionTestUtils.setField(service, "userAccountMapper", users);
        ReflectionTestUtils.setField(service, "notificationStreams", streams);
        ReflectionTestUtils.setField(service, "stringRedisTemplate", redis);
        when(redis.opsForSet()).thenReturn(sets);
        UserController controller = new UserController();
        ReflectionTestUtils.setField(controller, "userService", service);
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .defaultRequest(get("/").header("X-User-Context", "{\"id\":7}"))
                .addInterceptors(new UserLoginInterceptor(new ObjectMapper())).build();
    }

    private Notification row(long id, int type) {
        return Notification.builder().receiverUserId(7L).id(id).eventId(id + 10).notificationType(type)
                .createdAt(LocalDateTime.of(2026, 12, 20, 12, 0)).build();
    }

    @Test
    public void followHasNoArticleAndFavoritesDoNotExposeActor() throws Exception {
        when(mapper.selectList(any())).thenReturn(Arrays.asList(row(3, 1), row(2, 5), row(1, 6)));
        when(events.selectBatchIds(anyCollection())).thenReturn(Arrays.asList(
                ActivityEvent.builder().id(13L).actorUserId(8L).build(),
                ActivityEvent.builder().id(12L).actorUserId(8L).articleId(42L).contentExcerptSnapshot("private").build()));
        UserAccount actor = new UserAccount();
        actor.setId(8L);
        actor.setNickname("test");
        when(users.selectList(any())).thenReturn(Collections.singletonList(actor));
        mvc.perform(get(URL).param("size", "2"))
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.items[0].notificationType").value(1))
                .andExpect(jsonPath("$.data.items[0].actorUserId").value("8"))
                .andExpect(jsonPath("$.data.items[0].articleId").doesNotExist())
                .andExpect(jsonPath("$.data.items[1].articleId").value("42"))
                .andExpect(jsonPath("$.data.items[1].actorUserId").doesNotExist())
                .andExpect(jsonPath("$.data.items[1].actorNickname").doesNotExist())
                .andExpect(jsonPath("$.data.items[1].contentExcerptSnapshot").doesNotExist())
                .andExpect(jsonPath("$.data.hasMore").value(true));
        mvc.perform(get(URL).param("cursor", "bogus")).andExpect(jsonPath("$.code").value(400));
    }

    @Test
    public void coldCacheRebuildAndWarmCardinalityReturnNumericCount() throws Exception {
        when(redis.getExpire(KEY)).thenReturn(-2L, 300L);
        when(mapper.countUnread(7L)).thenReturn(2L);
        when(mapper.unreadIds(eq(7L), anyInt())).thenReturn(Arrays.asList(32L, 31L));
        when(sets.size(KEY)).thenReturn(2L);
        for (int i = 0; i < 2; i++) {
            mvc.perform(get(URL + "/unread-count")).andExpect(jsonPath("$.data.unreadCount").value(2));
        }
        verify(sets).add(KEY, "32", "31");
        verify(redis).expire(eq(KEY), anyLong(), eq(TimeUnit.MINUTES));
        verify(sets).size(KEY);
        verify(sets, never()).members(anyString());
        verify(mapper).countUnread(7L);
    }

    @Test
    public void foreignNotificationCannotChangeReadState() throws Exception {
        mvc.perform(put(URL + "/77/read")).andExpect(jsonPath("$.code").value(404));
        verify(mapper).markRead(eq(7L), eq(77L), any(LocalDateTime.class));
        verify(mapper).countOwned(7L, 77L);
        verifyZeroInteractions(sets, streams);
    }

    @Test
    public void readingTwiceOnlyBroadcastsOnce() throws Exception {
        when(mapper.markRead(eq(7L), eq(33L), any(LocalDateTime.class))).thenReturn(1, 0);
        when(mapper.countOwned(7L, 33L)).thenReturn(1);
        when(redis.getExpire(KEY)).thenReturn(300L);
        when(sets.size(KEY)).thenReturn(1L);
        for (int i = 0; i < 2; i++) {
            mvc.perform(put(URL + "/33/read")).andExpect(jsonPath("$.data.unreadCount").value(1));
        }
        verify(streams).publishRead(7L, 33L);
        verify(sets, times(2)).remove(KEY, "33");
    }

    @Test
    public void newNotificationDuringReadAllSurvivesCacheInvalidation() throws Exception {
        CountDownLatch clearing = new CountDownLatch(1);
        CountDownLatch allowDelete = new CountDownLatch(1);
        AtomicLong count = new AtomicLong(0);
        when(mapper.batchUpdateReadAt(any(LocalDateTime.class), eq(7L))).thenReturn(3);
        when(mapper.countUnread(7L)).thenAnswer(call -> count.get());
        when(mapper.unreadIds(eq(7L), anyInt())).thenReturn(Collections.singletonList(44L));
        when(mapper.insert(any(Notification.class))).thenAnswer(call -> {
            ((Notification) call.getArgument(0)).setId(44L);
            count.incrementAndGet();
            return 1;
        });
        when(redis.delete(KEY)).thenAnswer(call -> {
            clearing.countDown();
            assertTrue(allowDelete.await(5, TimeUnit.SECONDS));
            return true;
        });
        CompletableFuture<Long> read = CompletableFuture.supplyAsync(() -> {
            UserContextDTO viewer = new UserContextDTO();
            viewer.setId(7L);
            UserContext.setUserContext(viewer);
            try {
                return service.readAllNotifications().get("unreadCount");
            } finally {
                UserContext.removeUserContext();
            }
        });
        assertTrue(clearing.await(5, TimeUnit.SECONDS));
        try {
            CompletableFuture.runAsync(() -> service.listenNotification(new ConsumerRecord<>("notification_topic", 0, 2L, "7",
                    "{\"receiverUserId\":7,\"eventId\":101,\"notificationType\":6}"))).get(5, TimeUnit.SECONDS);
        } finally {
            allowDelete.countDown();
        }
        assertEquals(Long.valueOf(1L), read.get(5, TimeUnit.SECONDS));
        mvc.perform(get(URL + "/unread-count")).andExpect(jsonPath("$.data.unreadCount").value(1));
        verify(sets).add(KEY, "44");
    }

    @Test
    public void readAllDeletesSetAndReturnsActualRemainingCount() throws Exception {
        when(mapper.batchUpdateReadAt(any(LocalDateTime.class), eq(7L))).thenReturn(2);
        when(mapper.countUnread(7L)).thenReturn(1L);
        mvc.perform(put(URL + "/read-all")).andExpect(jsonPath("$.data.unreadCount").value(1));
        verify(redis).delete(KEY);
        verify(streams).publishRead(7L, null);
    }
}
