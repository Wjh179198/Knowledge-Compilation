package com.wjh.knowledge.compilation.article.listener;

import com.alibaba.fastjson.JSON;
import com.wjh.knowledge.compilation.article.constant.KafkaConstant;
import com.wjh.knowledge.compilation.article.service.ArticlePublicationService;
import com.wjh.knowledge.compilation.article.vo.kafka.ArticleDeleteVO;
import com.wjh.knowledge.compilation.article.vo.kafka.ArticleToElasticsearchVO;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
@RequiredArgsConstructor
public class ArticleListenerService {

    private final ArticlePublicationService publications;

    @KafkaListener(topics = KafkaConstant.COMMENT_PUBLISH_TOPIC_NAME, groupId = KafkaConstant.COMMENT_PUBLISH_TOPIC_GROUP_NAME)
    public void listenCommentPublish(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) throws IOException {
        // key 是文章 ID，value 是评论 ID。重投时重新读取文章的最新计数。
        long articleId = Long.parseLong(record.key());
        if (articleId <= 0) throw new IllegalArgumentException("评论消息文章 ID 无效");
        publications.syncCommentCount(articleId);
        acknowledgment.acknowledge();
    }

    @KafkaListener(topics = KafkaConstant.ARTICLE_PUBLISH_TOPIC_NAME, groupId = KafkaConstant.ARTICLE_PUBLISH_TOPIC_GROUP_NAME)
    public void listenArticlePublish(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) throws IOException {
        ArticleToElasticsearchVO message = JSON.parseObject(record.value(), ArticleToElasticsearchVO.class);
        if (message == null || message.getId() == null) {
            throw new IllegalArgumentException("文章发布消息缺少文章 ID");
        }
        publications.process(message, record.timestamp());
        // 包括文章已删除、已经消费两种情况。事务提交失败时不会执行到这里。
        acknowledgment.acknowledge();
    }

    @KafkaListener(topics = KafkaConstant.ARTICLE_LIKE_TOPIC_NAME, groupId = KafkaConstant.ARTICLE_LIKE_TOPIC_GROUP_NAME)
    public void listenArticleLike(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) throws IOException {
        String articleId = record.value();
        publications.syncLikeCount(Long.parseLong(articleId));
        acknowledgment.acknowledge();
    }

    @KafkaListener(topics = KafkaConstant.ARTICLE_FAVORITE_TOPIC_NAME, groupId = KafkaConstant.ARTICLE_FAVORITE_TOPIC_GROUP_NAME)
    public void listenArticleFavorite(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) throws IOException {
        String articleId = record.value();
        publications.syncFavoriteCount(Long.parseLong(articleId));
        acknowledgment.acknowledge();
    }

    @KafkaListener(topics = KafkaConstant.ARTICLE_DELETE_TOPIC_NAME, groupId = KafkaConstant.ARTICLE_DELETE_TOPIC_GROUP_NAME)
    public void listenArticleDelete(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) throws IOException {
        ArticleDeleteVO articleDeleteVO = JSON.parseObject(record.value(), ArticleDeleteVO.class);
        if (articleDeleteVO == null || articleDeleteVO.getArticleId() == null) {
            throw new IllegalArgumentException("文章删除消息缺少文章 ID");
        }
        publications.syncDelete(articleDeleteVO);
        acknowledgment.acknowledge();
    }
}
