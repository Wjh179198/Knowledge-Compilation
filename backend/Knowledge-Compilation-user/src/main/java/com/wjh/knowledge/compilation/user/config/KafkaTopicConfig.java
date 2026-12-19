package com.wjh.knowledge.compilation.user.config;

import com.wjh.knowledge.compilation.user.constant.KafkaConstant;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class KafkaTopicConfig {

    /**
     * 创建用户注册Topic
     */
    @Bean
    public NewTopic userRegisterTopic () {
        return new NewTopic(KafkaConstant.USER_REGISTER_TOPIC_NAME,
                KafkaConstant.USER_REGISTER_TOPIC_PARTITION_NUM,
                KafkaConstant.USER_REGISTER_TOPIC_REPLICA_NUM);
    }

    /**
     * 创建用户更新Topic
     */
    @Bean
    public NewTopic userUpdateTopic () {
        return new NewTopic(KafkaConstant.USER_UPDATE_TOPIC_NAME,
                KafkaConstant.USER_UPDATE_TOPIC_PARTITION_NUM,
                KafkaConstant.USER_UPDATE_TOPIC_REPLICA_NUM);
    }

    /**
     * 创建用户关注Topic
     */
    @Bean
    public NewTopic userFollowTopic () {
        return new NewTopic(KafkaConstant.USER_FOLLOW_TOPIC_NAME,
                KafkaConstant.USER_FOLLOW_TOPIC_PARTITION_NUM,
                KafkaConstant.USER_FOLLOW_TOPIC_REPLICA_NUM);
    }

}
