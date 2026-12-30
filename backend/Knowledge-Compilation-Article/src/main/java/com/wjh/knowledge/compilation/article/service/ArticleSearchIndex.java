package com.wjh.knowledge.compilation.article.service;

import com.alibaba.fastjson.JSON;
import com.wjh.knowledge.compilation.article.constant.ElasticsearchConstant;
import com.wjh.knowledge.compilation.article.vo.kafka.ArticleToElasticsearchVO;
import org.elasticsearch.ElasticsearchStatusException;
import org.elasticsearch.action.delete.DeleteRequest;
import org.elasticsearch.action.index.IndexRequest;
import org.elasticsearch.action.update.UpdateRequest;
import org.elasticsearch.client.RequestOptions;
import org.elasticsearch.client.RestHighLevelClient;
import org.elasticsearch.common.xcontent.XContentType;
import org.elasticsearch.rest.RestStatus;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
public class ArticleSearchIndex {
    private final RestHighLevelClient restHighLevelClient;

    public ArticleSearchIndex(RestHighLevelClient restHighLevelClient) {
        this.restHighLevelClient = restHighLevelClient;
    }

    public void updateAuthorArticleCount(String authorId, long count) throws IOException {
        restHighLevelClient.update(new UpdateRequest(ElasticsearchConstant.USER_INDEX_NAME, "_doc", authorId)
                .doc("article_count", count).retryOnConflict(3), RequestOptions.DEFAULT);
    }

    public void updateCommentCount(String articleId, long count) throws IOException {
        restHighLevelClient.update(new UpdateRequest(ElasticsearchConstant.ARTICLE_INDEX_NAME, "_doc", articleId)
                .doc("commentCount", count).retryOnConflict(3), RequestOptions.DEFAULT);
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

    public void updateLikeCount(String articleId, Long count) throws IOException {
        restHighLevelClient.update(new UpdateRequest(ElasticsearchConstant.ARTICLE_INDEX_NAME, "_doc", articleId)
                .doc("likeCount", count).retryOnConflict(3), RequestOptions.DEFAULT);
    }

    public void updateFavoriteCount(String articleId, Long count) throws IOException {
        restHighLevelClient.update(new UpdateRequest(ElasticsearchConstant.ARTICLE_INDEX_NAME, "_doc", articleId)
                .doc("favoriteCount", count).retryOnConflict(3), RequestOptions.DEFAULT);
    }

    public void deleteArticle(String articleId) throws IOException {
        restHighLevelClient.delete(new DeleteRequest(ElasticsearchConstant.ARTICLE_INDEX_NAME, "_doc", articleId), RequestOptions.DEFAULT);
    }
}
