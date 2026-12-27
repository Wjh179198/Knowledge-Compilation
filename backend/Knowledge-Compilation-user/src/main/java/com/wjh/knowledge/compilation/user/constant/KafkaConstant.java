package com.wjh.knowledge.compilation.user.constant;

public class KafkaConstant {

    public static final String USER_REGISTER_TOPIC_NAME = "user_register_topic";

    public static final Integer USER_REGISTER_TOPIC_PARTITION_NUM = 3;

    public static final Short USER_REGISTER_TOPIC_REPLICA_NUM = 1;

    public static final String USER_UPDATE_TOPIC_NAME = "user_update_topic";

    public static final Integer USER_UPDATE_TOPIC_PARTITION_NUM = 3;

    public static final Short USER_UPDATE_TOPIC_REPLICA_NUM = 1;

    public static final String USER_FOLLOW_TOPIC_NAME = "user_follow_topic";

    public static final Integer USER_FOLLOW_TOPIC_PARTITION_NUM = 1; // 保证消息顺序消费

    public static final Short USER_FOLLOW_TOPIC_REPLICA_NUM = 1;

    public static final String NOTIFICATION_TOPIC_NAME = "notification_topic";

    public static final String USER_REGISTER_TOPIC_GROUP_NAME = "user_register_topic_group";

    public static final String USER_UPDATE_TOPIC_GROUP_NAME = "user_update_topic_group";

    public static final String USER_FOLLOW_TOPIC_GROUP_NAME = "user_follow_topic_group";

    public static final String NOTIFICATION_TOPIC_GROUP_NAME = "notification_topic_group";
}
