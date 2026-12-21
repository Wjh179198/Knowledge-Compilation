package com.wjh.knowledge.compilation.article.service;

import com.alibaba.fastjson.JSON;
import com.wjh.knowledge.compilation.article.constant.ElasticsearchConstant;
import com.wjh.knowledge.compilation.article.vo.kafka.ArticleToElasticsearchVO;
import org.elasticsearch.ElasticsearchStatusException;
import org.elasticsearch.action.index.IndexRequest;
import org.elasticsearch.action.update.UpdateRequest;
import org.elasticsearch.client.RequestOptions;
import org.elasticsearch.client.RestHighLevelClient;
import org.elasticsearch.common.xcontent.XContentType;
import org.elasticsearch.rest.RestStatus;
import org.elasticsearch.script.Script;
import org.elasticsearch.script.ScriptType;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Collections;

@Component
public class ArticleSearchIndex {
    private final RestHighLevelClient restHighLevelClient;

    public ArticleSearchIndex(RestHighLevelClient restHighLevelClient) {
        this.restHighLevelClient = restHighLevelClient;
    }

    public void incrementAuthorArticleCount(String authorId) throws IOException {
        Script script = new Script(ScriptType.INLINE, "painless",
                "def old = ctx._source.article_count; " +
                "long count = 0L; " +
                "if (old instanceof Number) { count = ((Number) old).longValue(); } " +
                "else if (old != null) { count = Long.parseLong(old.toString()); } " +
                "ctx._source.article_count = count + 1L;",
                Collections.emptyMap());
        restHighLevelClient.update(new UpdateRequest(ElasticsearchConstant.USER_INDEX_NAME, "_doc", authorId)
                .script(script).retryOnConflict(3), RequestOptions.DEFAULT);
    }

    public void indexArticle(ArticleToElasticsearchVO article) throws IOException {
        IndexRequest request = new IndexRequest(ElasticsearchConstant.ARTICLE_INDEX_NAME).id(article.getId())
                .create(true).source(JSON.toJSONString(article), XContentType.JSON);
        try {
            restHighLevelClient.index(request, RequestOptions.DEFAULT);
        } catch (ElasticsearchStatusException e) {
            // 重投不能把已产生的点赞和评论数覆盖为零。
            if (e.status() != RestStatus.CONFLICT) throw e;
        }
    }
}
