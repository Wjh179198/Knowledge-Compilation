package com.wjh.knowledge.compilation.user.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wjh.knowledge.compilation.user.context.UserContext;
import com.wjh.knowledge.compilation.user.entity.Notification;
import com.wjh.knowledge.compilation.user.interceptor.UserLoginInterceptor;
import com.wjh.knowledge.compilation.user.listener.UserListenerService;
import com.wjh.knowledge.compilation.user.mapper.NotificationMapper;
import com.wjh.knowledge.compilation.user.service.NotificationStreamService;
import com.wjh.knowledge.compilation.user.service.impl.UserServiceImpl;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.MediaType;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.concurrent.ThreadPoolExecutor;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

public class NotificationStreamTest {
    private static final String URL = "/knowledge/compilation/user/notifications/stream";
    private static final String SESSION = "user:login:token:session";
    private final NotificationMapper mapper = mock(NotificationMapper.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ThreadPoolExecutor executor = mock(ThreadPoolExecutor.class);
    private final NotificationStreamService streams = new NotificationStreamService(mapper, redis, executor);
    private final ValueOperations<String, String> tokens = mock(ValueOperations.class);
    private final SetOperations<String, String> unread = mock(SetOperations.class);
    private final ObjectMapper json = new ObjectMapper();
    private MockMvc mvc;

    @Before
    public void setup() {
        when(redis.opsForValue()).thenReturn(tokens);
        when(redis.opsForSet()).thenReturn(unread);
        when(tokens.get(SESSION)).thenReturn("{\"id\":7}");
        when(tokens.get("user:login:token:other")).thenReturn("{\"id\":8}");
        doAnswer(call -> {
            ((Runnable) call.getArgument(0)).run();
            return null;
        }).when(executor).execute(any(Runnable.class));
        UserController controller = new UserController();
        ReflectionTestUtils.setField(controller, "notificationStreams", streams);
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .addInterceptors(new UserLoginInterceptor(json)).build();
    }

    @After
    public void cleanup() {
        streams.shutdown();
        UserContext.removeUserContext();
    }

    private MvcResult open(long user, String token) throws Exception {
        return mvc.perform(get(URL).accept(MediaType.TEXT_EVENT_STREAM)
                        .header("Authorization", "Bearer " + token)
                        .header("X-User-Context", "{\"id\":" + user + "}"))
                .andExpect(status().isOk()).andExpect(request().asyncStarted())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM))
                .andExpect(header().string("X-Accel-Buffering", "no")).andReturn();
    }

    @Test
    public void rejectsGuestsExpiredSessionsAndMismatchedIdentities() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
        mvc.perform(get(URL).header("X-User-Context", "{\"id\":7}").header("Authorization", "Bearer expired"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(URL).header("X-User-Context", "{\"id\":8}").header("Authorization", "Bearer session"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    public void kafkaDeliversOnceToAllMatchingTabsWithDatabaseUnreadCount() throws Exception {
        verifyNotificationDelivery(6, true);
    }

    @Test
    public void followNotificationReachesAllTabsOnceWithoutUnreadCache() throws Exception {
        verifyNotificationDelivery(1, false);
    }

    private void verifyNotificationDelivery(int notificationType, boolean cacheReady) throws Exception {
        MvcResult first = open(7, "session");
        MvcResult second = open(7, "session");
        MvcResult other = open(8, "other");
        assertTrue(first.getResponse().getContentAsString().contains(":connected"));
        assertNull(UserContext.getUserContext());
        UserServiceImpl userService = new UserServiceImpl();
        ReflectionTestUtils.setField(userService, "notificationMapper", mapper);
        ReflectionTestUtils.setField(userService, "notificationStreams", streams);
        ReflectionTestUtils.setField(userService, "stringRedisTemplate", redis);
        UserListenerService listener = new UserListenerService();
        ReflectionTestUtils.setField(listener, "userService", userService);
        when(mapper.insert(any(Notification.class))).thenAnswer(call -> {
            Notification row = call.getArgument(0);
            assertEquals(Integer.valueOf(notificationType), row.getNotificationType());
            assertEquals(Long.valueOf(7L), row.getReceiverUserId());
            assertEquals(Long.valueOf(99L), row.getEventId());
            row.setId(9007199254740993L);
            return 1;
        }).thenThrow(new DuplicateKeyException("duplicate"));
        when(redis.getExpire("user:notification:7")).thenReturn(cacheReady ? 60L : -2L);
        when(mapper.countUnread(7L)).thenReturn(3L);
        Acknowledgment ack = mock(Acknowledgment.class);
        ConsumerRecord<String, String> record = new ConsumerRecord<>("notification_topic", 0, 1L, "7",
                "{\"receiverUserId\":7,\"eventId\":99,\"notificationType\":" + notificationType
                        + ",\"createdAt\":\"2026-12-27T18:28:49.830\"}");
        listener.listenNotification(record, ack);
        listener.listenNotification(record, ack);
        verify(ack, times(2)).acknowledge();
        verify(unread, times(cacheReady ? 1 : 0)).add("user:notification:7", "9007199254740993");
        verify(mapper).countUnread(7L);
        String frames = first.getResponse().getContentAsString();
        assertEquals(frames, second.getResponse().getContentAsString());
        assertFalse(other.getResponse().getContentAsString().contains("event:notification"));
        assertTrue(frames, frames.contains("event:notification\n"));
        assertEquals(frames.indexOf("data:"), frames.lastIndexOf("data:"));
        JsonNode data = json.readTree(frames.substring(frames.indexOf("data:") + 5));
        assertEquals("NOTIFICATION", data.get("type").asText());
        assertTrue(data.get("notificationId").isTextual());
        assertEquals("9007199254740993", data.get("notificationId").asText());
        assertEquals(3, data.get("unreadCount").asInt());
    }

    @Test
    public void readActionsAreDeliveredToOtherTabsAndDoNotLookLikeHeartbeats() throws Exception {
        MvcResult first = open(7, "session");
        MvcResult second = open(7, "session");
        when(mapper.countUnread(7L)).thenReturn(2L, 0L);
        streams.publishRead(7L, 88L);
        streams.publishRead(7L, null);
        String frames = first.getResponse().getContentAsString();
        assertEquals(frames, second.getResponse().getContentAsString());
        String[] messages = frames.split("data:");
        assertEquals(3, messages.length);
        JsonNode read = json.readTree(messages[1].split("\n")[0]);
        assertEquals("READ", read.get("action").asText());
        assertEquals("88", read.get("notificationId").asText());
        JsonNode all = json.readTree(messages[2]);
        assertEquals("READ_ALL", all.get("action").asText());
        assertEquals(0, all.get("unreadCount").asInt());
    }

    @Test
    public void disconnectedTabsAndExpiredTokensStopReceivingEvents() throws Exception {
        MvcResult first = open(7, "session");
        MvcResult second = open(7, "session");
        first.getRequest().getAsyncContext().complete();
        streams.heartbeat();
        assertFalse(first.getResponse().getContentAsString().contains(":ping"));
        assertTrue(second.getResponse().getContentAsString().contains(":ping"));
        when(tokens.get(SESSION)).thenReturn(null);
        streams.heartbeat();
        streams.publish(7L, 100L);
        verifyZeroInteractions(mapper);
        assertFalse(second.getResponse().getContentAsString().contains("data:"));
    }
}
