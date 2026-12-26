package com.wjh.knowledge.compilation.article.config;

import com.wjh.knowledge.compilation.article.constant.KafkaConstant;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.listener.SeekToCurrentErrorHandler;
import org.springframework.kafka.support.SeekUtils;

import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Configuration
public class ArticleSyncKafkaConfig {

    private static final Log LOG = LogFactory.getLog(ArticleSyncKafkaConfig.class);
    private static final String DLT = KafkaConstant.ARTICLE_PUBLISH_TOPIC_NAME + ".DLT";
    private static final int MAX_DELIVERY_ATTEMPTS = 3;
    private static final long DLT_SEND_TIMEOUT_SECONDS = 10;

    @Bean
    public NewTopic articlePublishDeadLetterTopic() {
        return new NewTopic(DLT, 1, KafkaConstant.ARTICLE_PUBLISH_TOPIC_REPLICA_NUM);
    }

    @Bean
    public NewTopic commentPublishDeadLetterTopic() {
        return new NewTopic(KafkaConstant.COMMENT_PUBLISH_TOPIC_NAME + ".DLT", 1, KafkaConstant.COMMENT_PUBLISH_TOPIC_REPLICA_NUM);
    }

    @Bean
    public SeekToCurrentErrorHandler articleSyncErrorHandler(KafkaTemplate<Object, Object> kafkaTemplate) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate,
                (record, failure) -> new TopicPartition(record.topic() + ".DLT", -1)) {
            @Override
            protected void publish(ProducerRecord<Object, Object> record, KafkaOperations<Object, Object> operations) {
                try {
                    operations.send(record).get(DLT_SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new DeadLetterPublishException(e);
                } catch (ExecutionException | TimeoutException | RuntimeException e) {
                    throw new DeadLetterPublishException(e);
                }
            }
        };

        SeekToCurrentErrorHandler handler = new SeekToCurrentErrorHandler(recoverer, MAX_DELIVERY_ATTEMPTS) {
            @Override
            public void handle(Exception failure, List<ConsumerRecord<?, ?>> records,
                               Consumer<?, ?> consumer, MessageListenerContainer container) {
                try {
                    super.handle(failure, records, consumer, container);
                } catch (DeadLetterPublishException e) {
                    // Spring Kafka 2.2 在恢复器抛异常时会跳过 seek，需要将未处理的记录重新定位。
                    SeekUtils.doSeeks(records, consumer, e, false, (record, error) -> false, LOG);
                    throw e;
                }
            }
        };
        handler.setCommitRecovered(true);
        return handler;
    }

    private static class DeadLetterPublishException extends KafkaException {
        private DeadLetterPublishException(Throwable cause) {
            super("文章发布死信发布失败", cause);
        }
    }
}
