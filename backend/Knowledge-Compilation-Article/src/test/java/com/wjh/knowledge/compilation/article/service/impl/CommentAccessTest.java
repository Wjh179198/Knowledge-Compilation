package com.wjh.knowledge.compilation.article.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wjh.knowledge.compilation.article.context.UserContext;
import com.wjh.knowledge.compilation.article.controller.ArticleController;
import com.wjh.knowledge.compilation.article.entity.ArticleComment;
import com.wjh.knowledge.compilation.article.interceptor.ArticleLoginInterceptor;
import com.wjh.knowledge.compilation.article.mapper.ArticleCommentMapper;
import com.wjh.knowledge.compilation.article.mapper.ArticleMapper;
import org.junit.Before;
import org.junit.Test;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

public class CommentAccessTest {
    private static final String PATH = "/knowledge/compilation/article/42/comments";
    private final ArticleCommentMapper comments = mock(ArticleCommentMapper.class);
    private MockMvc mvc;

    @Before
    public void setup() {
        UserContext.removeUserContext();
        ArticleController controller = new ArticleController();
        ArticleServiceImpl service = new ArticleServiceImpl();
        ArticleMapper articles = mock(ArticleMapper.class);
        when(articles.selectCount(any())).thenReturn(1);
        ReflectionTestUtils.setField(service, "articleMapper", articles);
        ReflectionTestUtils.setField(service, "articleCommentMapper", comments);
        ReflectionTestUtils.setField(controller, "articleService", service);
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .addInterceptors(new ArticleLoginInterceptor(new ObjectMapper())).build();
    }

    private ArticleComment row(long id) {
        ArticleComment item = new ArticleComment();
        item.setId(id);
        item.setArticleId(42L);
        item.setAuthorId(7L);
        item.setAuthorNickname("林舟");
        item.setContent("评论");
        item.setCreatedAt(LocalDateTime.ofInstant(Instant.ofEpochMilli(1000), ZoneId.systemDefault()));
        item.setReplyCount(0L);
        return item;
    }

    @Test
    public void guestsCannotReadCommentsOrReplies() throws Exception {
        mvc.perform(get(PATH)).andExpect(jsonPath("$.code").value(401));
        mvc.perform(get(PATH).param("rootCommentId", "301")).andExpect(jsonPath("$.code").value(401));
        verifyZeroInteractions(comments);
    }

    @Test
    public void authenticatedUsersReadRootsWithCursor() throws Exception {
        when(comments.selectList(any())).thenAnswer(call -> {
            QueryWrapper<ArticleComment> query = call.getArgument(0);
            String sql = query.getSqlSegment();
            assertTrue(sql, sql.contains("root_comment_id IS NULL") && sql.endsWith("LIMIT 2"));
            return Arrays.asList(row(9), row(8));
        });
        mvc.perform(get(PATH).header("X-User-Context", "{\"id\":7}").param("size", "1"))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].createdAt").value("1970-01-01T00:00:01Z"))
                .andExpect(jsonPath("$.data.nextCursor").value("1000:9"));
    }

    @Test
    public void authenticatedUsersReadReplies() throws Exception {
        ArticleComment reply = row(8);
        reply.setRootCommentId(9007199254740993L);
        reply.setParentCommentId(9L);
        reply.setReplyToUserId(3L);
        reply.setReplyToUserNickname("小雨");
        when(comments.selectList(any())).thenReturn(Collections.singletonList(reply));
        mvc.perform(get(PATH).header("X-User-Context", "{\"id\":7}")
                        .param("rootCommentId", "9007199254740993").param("cursor", "1000:9"))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.items[0].replyToNickname").value("小雨"))
                .andExpect(jsonPath("$.data.hasMore").value(false));
    }

    @Test
    public void guestsCannotPublish() throws Exception {
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"test\"}"))
                .andExpect(jsonPath("$.code").value(401));
        verifyZeroInteractions(comments);
    }
}
