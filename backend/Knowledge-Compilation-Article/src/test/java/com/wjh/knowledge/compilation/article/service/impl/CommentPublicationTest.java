package com.wjh.knowledge.compilation.article.service.impl;

import com.wjh.knowledge.compilation.article.client.UserAudienceClient;
import com.wjh.knowledge.compilation.article.context.UserContext;
import com.wjh.knowledge.compilation.article.dto.ArticleCommentDTO;
import com.wjh.knowledge.compilation.article.dto.UserContextDTO;
import com.wjh.knowledge.compilation.article.entity.Article;
import com.wjh.knowledge.compilation.article.entity.ArticleComment;
import com.wjh.knowledge.compilation.article.mapper.ArticleCommentMapper;
import com.wjh.knowledge.compilation.article.mapper.ArticleMapper;
import com.wjh.knowledge.compilation.article.mapper.ArticleStatsMapper;
import com.wjh.knowledge.compilation.article.result.Result;
import com.wjh.knowledge.compilation.article.vo.PostCommentVO;
import com.wjh.knowledge.compilation.article.vo.kafka.NotificationMessage;
import org.junit.After;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.concurrent.SettableListenableFuture;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.*;

public class CommentPublicationTest {
    @After
    public void clear() {
        UserContext.removeUserContext();
    }

    @Test
    public void replyReturnsTotalAndSendsArticleKeyOnlyFromCommitListener() {
        ArticleServiceImpl service = new ArticleServiceImpl();
        ArticleMapper articles = mock(ArticleMapper.class);
        ArticleStatsMapper stats = mock(ArticleStatsMapper.class);
        ArticleCommentMapper comments = mock(ArticleCommentMapper.class);
        ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        ReflectionTestUtils.setField(service, "articleMapper", articles);
        ReflectionTestUtils.setField(service, "articleStatsMapper", stats);
        ReflectionTestUtils.setField(service, "articleCommentMapper", comments);
        ReflectionTestUtils.setField(service, "events", events);
        ReflectionTestUtils.setField(service, "kafkaTemplate", kafka);
        UserAudienceClient users = mock(UserAudienceClient.class);
        when(users.insertActivity(any())).thenReturn(Result.success(1001L, "OK"));
        ReflectionTestUtils.setField(service, "users", users);

        UserContextDTO viewer = new UserContextDTO();
        viewer.setId(7L);
        UserContext.setUserContext(viewer);
        ArticleComment parent = new ArticleComment();
        parent.setId(301L);
        parent.setAuthorId(9L);
        when(articles.selectOne(any())).thenReturn(Article.builder().id(42L).build());
        when(comments.selectOne(any())).thenReturn(parent);
        when(comments.insert(any())).thenAnswer(call -> {
            ((ArticleComment) call.getArgument(0)).setId(302L);
            return 1;
        });
        when(comments.incrementReplyCount(42L, 301L)).thenReturn(1);
        when(stats.incrementCommentCount(42L)).thenReturn(1);
        when(stats.selectCommentCount(42L)).thenReturn(12L);

        ArticleCommentDTO dto = new ArticleCommentDTO();
        dto.setContent("回复");
        dto.setParentCommentId("301");
        PostCommentVO result = service.postComment(42L, dto);
        assertEquals(Long.valueOf(12), result.getCommentCount());
        assertEquals(Integer.valueOf(0), result.getComment().getReplyCount());
        verify(comments).incrementReplyCount(42L, 301L);
        verifyZeroInteractions(kafka);
        ArgumentCaptor<Object> published = ArgumentCaptor.forClass(Object.class);
        verify(events, times(2)).publishEvent(published.capture());
        ArticleComment comment = (ArticleComment) published.getAllValues().get(0);
        NotificationMessage notification = (NotificationMessage) published.getAllValues().get(1);
        assertEquals(Long.valueOf(1001L), notification.getEventId());
        assertEquals(Long.valueOf(9L), notification.getReceiverUserId());
        assertEquals(Integer.valueOf(2), notification.getNotificationType());
        when(kafka.send("comment_publish_topic", "42", "302")).thenReturn(new SettableListenableFuture<>());
        service.sendCommentPublication(comment);
        verify(kafka).send("comment_publish_topic", "42", "302");
    }
}
