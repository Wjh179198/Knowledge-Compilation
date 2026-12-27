package com.wjh.knowledge.compilation.user.listener;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.PropertyNamingStrategy;
import com.alibaba.fastjson.serializer.SerializeConfig;
import com.wjh.knowledge.compilation.user.constant.ElasticsearchConstant;
import com.wjh.knowledge.compilation.user.constant.KafkaConstant;
import com.wjh.knowledge.compilation.user.service.UserService;
import com.wjh.knowledge.compilation.user.vo.kafka.UserFollowVO;
import com.wjh.knowledge.compilation.user.vo.kafka.UserToElasticsearchVO;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.elasticsearch.action.index.IndexRequest;
import org.elasticsearch.action.update.UpdateRequest;
import org.elasticsearch.client.RequestOptions;
import org.elasticsearch.client.RestHighLevelClient;
import org.elasticsearch.common.xcontent.XContentType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
public class UserListenerService {

    private static final SerializeConfig INDEX_JSON_CONFIG = new SerializeConfig();

    static {
        INDEX_JSON_CONFIG.propertyNamingStrategy = PropertyNamingStrategy.SnakeCase;
    }

    @Autowired
    private RestHighLevelClient restHighLevelClient;

    @Autowired
    private UserService userService;

    @KafkaListener(topics = KafkaConstant.USER_REGISTER_TOPIC_NAME, groupId = KafkaConstant.USER_REGISTER_TOPIC_GROUP_NAME)
    public void listenUserRegister(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) throws IOException {
        UserToElasticsearchVO userAccount = readUser(record);
        IndexRequest indexRequest = new IndexRequest(ElasticsearchConstant.USER_INDEX_NAME).id(userAccount.getId());
        indexRequest.source(JSON.toJSONString(userAccount, INDEX_JSON_CONFIG), XContentType.JSON);
        restHighLevelClient.index(indexRequest, RequestOptions.DEFAULT);
        acknowledgment.acknowledge();
    }

    @KafkaListener(topics = KafkaConstant.USER_UPDATE_TOPIC_NAME, groupId = KafkaConstant.USER_UPDATE_TOPIC_GROUP_NAME)
    public void listenUserUpdate(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) throws IOException {
        UserToElasticsearchVO userAccount = readUser(record);
        // 旧版资料更新消息可能带有过时的文章数，序列化时忽略该字段。
        userAccount.setArticleCount(null);
        UpdateRequest updateRequest = new UpdateRequest(ElasticsearchConstant.USER_INDEX_NAME, "_doc", userAccount.getId());
        updateRequest.doc(JSON.toJSONString(userAccount, INDEX_JSON_CONFIG), XContentType.JSON);
        restHighLevelClient.update(updateRequest, RequestOptions.DEFAULT);
        acknowledgment.acknowledge();
    }

    @KafkaListener(topics = KafkaConstant.USER_FOLLOW_TOPIC_NAME, groupId = KafkaConstant.USER_FOLLOW_TOPIC_GROUP_NAME)
    public void listenUserFollow(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) throws IOException {
        UserFollowVO event = readUserFollow(record);
        userService.sync(event);
        acknowledgment.acknowledge();
    }

    @KafkaListener(topics = KafkaConstant.NOTIFICATION_TOPIC_NAME, groupId = KafkaConstant.NOTIFICATION_TOPIC_GROUP_NAME)
    public void listenNotification(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) {
        userService.listenNotification(record);
        acknowledgment.acknowledge();
    }

    private UserToElasticsearchVO readUser(ConsumerRecord<String, String> record) {
        UserToElasticsearchVO user = JSON.parseObject(record.value(), UserToElasticsearchVO.class);
        if (user == null || user.getId() == null || user.getId().trim().isEmpty()) {
            throw new IllegalArgumentException("用户同步消息缺少用户 ID");
        }
        return user;
    }

    private UserFollowVO readUserFollow(ConsumerRecord<String, String> record) {
        UserFollowVO event = JSON.parseObject(record.value(), UserFollowVO.class);
        if (event == null
                || (!"1".equals(event.getType()) && !"0".equals(event.getType()))
                || event.getFollowerId() == null || event.getFolloweeId() == null) {
            throw new IllegalArgumentException("无效的关注同步消息");
        }
        return event;
    }
}
