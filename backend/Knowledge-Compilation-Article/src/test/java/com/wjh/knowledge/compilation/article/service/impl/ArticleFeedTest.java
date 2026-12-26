package com.wjh.knowledge.compilation.article.service.impl;

import com.wjh.knowledge.compilation.article.client.UserAudienceClient;
import com.wjh.knowledge.compilation.article.context.UserContext;
import com.wjh.knowledge.compilation.article.controller.ArticleController;
import com.wjh.knowledge.compilation.article.dto.UserContextDTO;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import com.wjh.knowledge.compilation.article.mapper.ArticleMapper;
import com.wjh.knowledge.compilation.article.vo.ArticleFeedVO;
import com.wjh.knowledge.compilation.article.vo.kafka.ArticleToElasticsearchVO;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.data.redis.core.DefaultTypedTuple;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

public class ArticleFeedTest {
    private final ThreadPoolExecutor pool = (ThreadPoolExecutor) Executors.newFixedThreadPool(2);
    private final ZSetOperations<String, String> zset = mock(ZSetOperations.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final RedisConnection connection = mock(RedisConnection.class);
    private final List<Object> results = new ArrayList<>();
    private final ArticleMapper mapper = mock(ArticleMapper.class);
    private final UserAudienceClient users = mock(UserAudienceClient.class);
    private final Set<ZSetOperations.TypedTuple<String>> inbox = new LinkedHashSet<>();
    private final Set<String> verified = new HashSet<>();
    private final ArticleServiceImpl service = new ArticleServiceImpl() {
        @Override
        List<ArticleToElasticsearchVO> loadFeedDocuments(List<String> ids) {
            return ids.stream().filter(id -> !"103".equals(id) && !"105".equals(id))
                    .map(id -> ArticleToElasticsearchVO.builder().id(id)
                            .authorId("104".equals(id) ? "8" : "1").build()).collect(Collectors.toList());
        }
    };

    @Before
    public void setup() {
        UserContextDTO viewer = new UserContextDTO();
        viewer.setId(7L);
        UserContext.setUserContext(viewer);
        when(redis.executePipelined(any(RedisCallback.class))).thenAnswer(call -> {
            RedisCallback<?> callback = call.getArgument(0);
            callback.doInRedis(connection);
            return results;
        });
        SetOperations<String, String> sets = mock(SetOperations.class);
        when(redis.opsForZSet()).thenReturn(zset);
        when(redis.opsForSet()).thenReturn(sets);
        when(zset.reverseRangeByScoreWithScores(eq("user:follow:article:7"), eq(0d), anyDouble())).thenReturn(inbox);
        when(sets.members("user:follow:verified:7")).thenReturn(verified);
        ReflectionTestUtils.setField(service, "articleMapper", mapper);
        ReflectionTestUtils.setField(service, "threadPoolExecutor", pool);
        ReflectionTestUtils.setField(service, "stringRedisTemplate", redis);
        ReflectionTestUtils.setField(service, "users", users);
    }

    @After
    public void clear() {
        pool.shutdownNow();
        UserContext.removeUserContext();
    }

    private DefaultTypedTuple<String> row(long id, double millis) {
        return new DefaultTypedTuple<>(String.format(Locale.ROOT, "%019d", id), millis);
    }

    private List<String> ids(ArticleFeedVO page) {
        return page.getItems().stream().map(ArticleToElasticsearchVO::getId).collect(Collectors.toList());
    }

    @Test
    public void inboxAndVerifiedQueriesRunConcurrently() throws Exception {
        CyclicBarrier bothStarted = new CyclicBarrier(2);
        verified.add("2");
        when(zset.reverseRangeByScoreWithScores(eq("user:follow:article:7"), eq(0d), anyDouble()))
                .thenAnswer(call -> {
                    bothStarted.await(3, TimeUnit.SECONDS);
                    return Collections.singleton(new DefaultTypedTuple<>("9", 1000d));
                });
        results.add(Collections.singleton(row(10, 1001)));
        when(connection.zRevRangeByScoreWithScores(any(byte[].class), anyDouble(), anyDouble(), anyLong(), anyLong()))
                .thenAnswer(call -> {
                    bothStarted.await(3, TimeUnit.SECONDS);
                    return null;
                });
        assertEquals(Arrays.asList("10", "9"), ids(service.getArticleFeed(2, null)));
    }

    @Test
    public void mergesSourcesByTimeAndNumericIdAcrossTiedPages() throws Exception {
        verified.add("2");
        for (String id : Arrays.asList("99", "100", "101")) inbox.add(new DefaultTypedTuple<>(id, 1000d));
        results.add(new LinkedHashSet<>(Arrays.asList(row(3, 1001), row(101, 1000), row(150, 999))));
        ArticleFeedVO first = service.getArticleFeed(2, null);
        assertEquals(Arrays.asList("3", "101"), ids(first));
        assertTrue(first.getHasMore());
        assertEquals("1000:101", first.getNextCursor());
        results.clear();
        results.add(new LinkedHashSet<>(Arrays.asList(row(101, 1000), row(100, 1000))));
        results.add(Collections.singleton(row(150, 999)));
        ArticleFeedVO second = service.getArticleFeed(3, first.getNextCursor());
        assertEquals(Arrays.asList("100", "99", "150"), ids(second));
        assertFalse(second.getHasMore());
        assertNull(second.getNextCursor());
        byte[] key = "article:verified:2".getBytes(StandardCharsets.UTF_8);
        verify(connection).zRevRangeByScoreWithScores(key, 0, Double.POSITIVE_INFINITY, 0, 3);
        verify(connection).zRevRangeByScoreWithScores(key, 1000, 1000);
        verify(connection).zRevRangeByScoreWithScores(key, 0, 999, 0, 4);
        verifyZeroInteractions(mapper, users);
    }

    @Test
    public void missingDocumentsDoNotTriggerRefillOrChangeCursor() throws Exception {
        for (int id = 100; id <= 105; id++) inbox.add(new DefaultTypedTuple<>(String.valueOf(id), 1000d));
        ArticleFeedVO page = service.getArticleFeed(2, null);
        verifyZeroInteractions(mapper);
        verifyZeroInteractions(users, connection);
        assertEquals(Collections.singletonList("104"), ids(page));
        assertEquals("1000:104", page.getNextCursor());
        ArticleFeedVO empty = service.getArticleFeed(1, page.getNextCursor());
        assertTrue(empty.getItems().isEmpty());
        assertTrue(empty.getHasMore());
        assertEquals("1000:103", empty.getNextCursor());
        assertEquals(Arrays.asList("102", "101"), ids(service.getArticleFeed(2, empty.getNextCursor())));
    }

    @Test
    public void pullsMultipleVerifiedAuthorsInOnePipeline() throws Exception {
        verified.addAll(Arrays.asList("2", "3"));
        results.add(Collections.singleton(row(9, 1000)));
        results.add(Collections.singleton(row(10, 1000)));
        ArticleFeedVO page = service.getArticleFeed(1, null);
        assertEquals(Collections.singletonList("10"), ids(page));
        assertEquals("1000:10", page.getNextCursor());
        verify(redis).executePipelined(any(RedisCallback.class));
        for (String author : verified) {
            verify(connection).zRevRangeByScoreWithScores(("article:verified:" + author).getBytes(StandardCharsets.UTF_8),
                    0, Double.POSITIVE_INFINITY, 0, 2);
        }
        verifyZeroInteractions(mapper, users);
    }

    @Test
    public void firstPageNeedsNoCursorAndRejectsBadInputAndGuests() throws Exception {
        ArticleController controller = new ArticleController();
        ReflectionTestUtils.setField(controller, "articleService", service);
        String path = "/knowledge/compilation/article/feed";
        org.springframework.test.web.servlet.MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();
        mvc.perform(post(path).param("size", "20")).andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.hasMore").value(false));
        mvc.perform(post(path).param("size", "20").param("cursor", "123_bad")).andExpect(jsonPath("$.code").value(400));
        mvc.perform(post(path).param("size", "51")).andExpect(jsonPath("$.code").value(400));
        UserContext.removeUserContext();
        mvc.perform(post(path).param("size", "20")).andExpect(jsonPath("$.code").value(401));
    }
}
