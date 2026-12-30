package com.wjh.knowledge.compilation.article.config;

import com.wjh.knowledge.compilation.article.constant.KafkaConstant;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class KafkaTopicConfig {

    /**
     * 创建文章发布主题
     * @return NewTopic
     */
    @Bean
    public NewTopic articlePublishTopic() {
        return new NewTopic(KafkaConstant.ARTICLE_PUBLISH_TOPIC_NAME,
                KafkaConstant.ARTICLE_PUBLISH_TOPIC_PARTITION_NUM,
                KafkaConstant.ARTICLE_PUBLISH_TOPIC_REPLICA_NUM);
    }

    /**
     * 创建评论发布主题
     * @return NewTopic
     */
    @Bean
    public NewTopic commentPublishTopic() {
        return new NewTopic(KafkaConstant.COMMENT_PUBLISH_TOPIC_NAME,
                KafkaConstant.COMMENT_PUBLISH_TOPIC_PARTITION_NUM,
                KafkaConstant.COMMENT_PUBLISH_TOPIC_REPLICA_NUM);
    }

    /**
     * 创建通知主题
     * @return NewTopic
     */
    @Bean
    public NewTopic notificationTopic() {
        return new NewTopic(KafkaConstant.NOTIFICATION_TOPIC_NAME,
                KafkaConstant.NOTIFICATION_TOPIC_PARTITION_NUM,
                KafkaConstant.NOTIFICATION_TOPIC_REPLICA_NUM);
    }

    /**
     * 创建文章点赞主题
     * @return NewTopic
     */
    @Bean
    public NewTopic articleLikeTopic() {
        return new NewTopic(KafkaConstant.ARTICLE_LIKE_TOPIC_NAME,
                KafkaConstant.ARTICLE_LIKE_TOPIC_PARTITION_NUM,
                KafkaConstant.ARTICLE_LIKE_TOPIC_REPLICA_NUM);
    }

    /**
     * 创建文章收藏主题
     * @return NewTopic
     */
    @Bean
    public NewTopic articleFavoriteTopic() {
        return new NewTopic(KafkaConstant.ARTICLE_FAVORITE_TOPIC_NAME,
                KafkaConstant.ARTICLE_FAVORITE_TOPIC_PARTITION_NUM,
                KafkaConstant.ARTICLE_FAVORITE_TOPIC_REPLICA_NUM);
    }

    /**
     * 创建文章删除主题
     * @return NewTopic
     */
    @Bean
    public NewTopic articleDeleteTopic() {
        return new NewTopic(KafkaConstant.ARTICLE_DELETE_TOPIC_NAME,
                KafkaConstant.ARTICLE_DELETE_TOPIC_PARTITION_NUM,
                KafkaConstant.ARTICLE_DELETE_TOPIC_REPLICA_NUM);
    }
}
