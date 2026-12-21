package com.wjh.knowledge.compilation.article.service.impl;

import com.wjh.knowledge.compilation.article.client.UserAudienceClient;
import com.wjh.knowledge.compilation.article.context.UserContext;
import com.wjh.knowledge.compilation.article.dto.ArticlePublishDTO;
import com.wjh.knowledge.compilation.article.dto.UserContextDTO;
import com.wjh.knowledge.compilation.article.entity.Article;
import com.wjh.knowledge.compilation.article.entity.ArticleStats;
import com.wjh.knowledge.compilation.article.mapper.ArticleContentMapper;
import com.wjh.knowledge.compilation.article.mapper.ArticleMapper;
import com.wjh.knowledge.compilation.article.mapper.ArticleStatsMapper;
import com.wjh.knowledge.compilation.article.vo.kafka.ArticleToElasticsearchVO;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.*;

public class ArticlePublishCountTest {
    private final ArticleServiceImpl service = new ArticleServiceImpl();
    private final UserAudienceClient users = mock(UserAudienceClient.class);
    private final ArticleStatsMapper stats = mock(ArticleStatsMapper.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final ArticlePublishDTO dto = new ArticlePublishDTO();

    @Before
    public void prepare() {
        UserContextDTO author = new UserContextDTO();
        author.setId(7L);
        UserContext.setUserContext(author);
        dto.setTitle("标题");
        dto.setBody("正文");
        ArticleMapper articles = mock(ArticleMapper.class);
        when(articles.insert(any(Article.class))).thenAnswer(call -> {
            Article article = call.getArgument(0);
            article.setId(42L);
            return 1;
        });
        ReflectionTestUtils.setField(service, "articleMapper", articles);
        ReflectionTestUtils.setField(service, "articleContentMapper", mock(ArticleContentMapper.class));
        ReflectionTestUtils.setField(service, "articleStatsMapper", stats);
        ReflectionTestUtils.setField(service, "users", users);
        ReflectionTestUtils.setField(service, "events", events);
    }

    @After
    public void clear() {
        UserContext.removeUserContext();
    }

    @Test
    public void incrementsAuthorOnceAfterLocalWritesBeforeEvent() {
        assertEquals("42", service.publishArticle(dto));
        InOrder order = inOrder(stats, users, events);
        order.verify(stats).insert(any(ArticleStats.class));
        order.verify(users).incrementArticleCount(7L);
        order.verify(events).publishEvent(any(ArticleToElasticsearchVO.class));
        verifyNoMoreInteractions(users);
    }

    @Test
    public void failedRpcStopsPublication() {
        doThrow(new IllegalStateException("RPC failed")).when(users).incrementArticleCount(7L);
        try {
            service.publishArticle(dto);
            fail("Expected RPC failure");
        } catch (IllegalStateException expected) {
            assertEquals("RPC failed", expected.getMessage());
        }
        verifyZeroInteractions(events);
    }
}
