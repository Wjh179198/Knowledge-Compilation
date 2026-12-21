package com.wjh.knowledge.compilation.article.service.impl;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.wjh.knowledge.compilation.article.vo.kafka.ArticleToElasticsearchVO;
import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;

public class ArticleIndexFieldsTest {
    @Test
    public void keepsShortTextAndStopsAfterFiftyCodePoints() {
        assertEquals("第一行\n第二行", ArticleServiceImpl.articlePrefix("第一行\n第二行"));
        String prefix = String.join("", Collections.nCopies(49, "文")) + "😀";
        assertEquals(prefix, ArticleServiceImpl.articlePrefix(prefix));
        assertEquals(prefix, ArticleServiceImpl.articlePrefix(prefix + "多余内容"));
    }

    @Test
    public void kafkaRoundTripPreservesIndexFields() {
        String time = "2026-12-21T10:00:00.123Z";
        ArticleToElasticsearchVO message = ArticleToElasticsearchVO.builder()
                .id("42").authorId("3").articlePrefix("正文").publishedAt(time).build();
        ArticleToElasticsearchVO received = JSON.parseObject(JSON.toJSONString(message), ArticleToElasticsearchVO.class);
        JSONObject source = JSON.parseObject(JSON.toJSONString(received));
        assertEquals("正文", source.getString("articlePrefix"));
        assertEquals(time, source.getString("publishedAt"));
        assertEquals("3", source.getString("authorId"));
    }
}
