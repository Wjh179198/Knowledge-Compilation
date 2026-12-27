package com.wjh.knowledge.compilation.user.controller;

import com.wjh.knowledge.compilation.user.dto.ArticleAudiencePage;
import com.wjh.knowledge.compilation.user.entity.UserAccount;
import com.wjh.knowledge.compilation.user.mapper.UserAccountMapper;
import com.wjh.knowledge.compilation.user.mapper.UserFollowMapper;
import com.wjh.knowledge.compilation.user.mapper.UserStatsMapper;
import org.junit.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

public class ArticleCountRpcTest {
    @Test
    public void readsCurrentCountAndDistinguishesMissingStatsFromZero() throws Exception {
        UserStatsMapper stats = mock(UserStatsMapper.class);
        when(stats.getArticleCount(7L)).thenReturn(0L, 3000000000L);
        when(stats.getArticleCount(8L)).thenReturn(null);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new ArticleAudienceController(null, null, stats, null)).build();
        mvc.perform(get("/internal/users/7/article-count")).andExpect(status().isOk()).andExpect(content().string("0"));
        mvc.perform(get("/internal/users/7/article-count")).andExpect(status().isOk()).andExpect(content().string("3000000000"));
        mvc.perform(get("/internal/users/8/article-count")).andExpect(status().isNotFound());
    }

    @Test
    public void verifiedAuthorSkipsFollowerQuery() {
        UserAccountMapper accounts = mock(UserAccountMapper.class);
        UserFollowMapper follows = mock(UserFollowMapper.class);
        UserAccount author = new UserAccount();
        author.setIsVerified(1);
        when(accounts.selectById(7L)).thenReturn(author);
        ArticleAudiencePage page = new ArticleAudienceController(accounts, follows, null, null).getAudience(7L, 0L);
        assertTrue(page.getVerified());
        assertTrue(page.getFollowers().isEmpty());
        assertNull(page.getNextCursor());
        verifyZeroInteractions(follows);
    }

    @Test
    public void returnsSuccessOnlyWhenAuthorStatsUpdated() throws Exception {
        UserStatsMapper stats = mock(UserStatsMapper.class);
        when(stats.incrementArticleCount(7L)).thenReturn(1);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new ArticleAudienceController(null, null, stats, null)).build();
        mvc.perform(post("/internal/users/7/article-count/increment")).andExpect(status().isNoContent());
        mvc.perform(post("/internal/users/8/article-count/increment")).andExpect(status().isNotFound());
        verify(stats).incrementArticleCount(7L);
        verify(stats).incrementArticleCount(8L);
    }
}
