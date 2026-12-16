package com.wjh.knowledge.compilation.search.listener;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.PropertyNamingStrategy;
import com.alibaba.fastjson.serializer.SerializeConfig;
import com.wjh.knowledge.compilation.search.constant.ElasticsearchConstant;
import com.wjh.knowledge.compilation.search.constant.KafkaConstant;
import com.wjh.knowledge.compilation.search.vo.UserToElasticsearchVO;
import lombok.extern.slf4j.Slf4j;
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

@Component
@Slf4j
public class UserListenerService {

    private static final SerializeConfig INDEX_JSON_CONFIG = new SerializeConfig();

    static {
        INDEX_JSON_CONFIG.propertyNamingStrategy = PropertyNamingStrategy.SnakeCase;
    }

    @Autowired
    private RestHighLevelClient restHighLevelClient;

    @KafkaListener(topics = KafkaConstant.USER_REGISTER_TOPIC_NAME, groupId = KafkaConstant.USER_REGISTER_TOPIC_GROUP_NAME)
    public void listenUserRegister (ConsumerRecord<String, String> record, Acknowledgment acknowledgment) {
        UserToElasticsearchVO userAccount;
        try {
            userAccount = JSON.parseObject(record.value(), UserToElasticsearchVO.class);
        } catch (Exception e) {
            log.error("用户信息反序列化失败, 消息: {}", record.value());
            throw new RuntimeException(e);
        }
        IndexRequest indexRequest = new IndexRequest(ElasticsearchConstant.USER_INDEX_NAME).id(userAccount.getId());
        indexRequest.source(JSON.toJSONString(userAccount, INDEX_JSON_CONFIG), XContentType.JSON);
        try {
            restHighLevelClient.index(indexRequest, RequestOptions.DEFAULT);
        } catch (Exception e) {
            log.error("用户信息同步至Elasticsearch失败, 用户id: {}", userAccount.getId());
        }
        acknowledgment.acknowledge(); // 手动确认 提交offset
    }

    @KafkaListener(topics = KafkaConstant.USER_UPDATE_TOPIC_NAME, groupId = KafkaConstant.USER_UPDATE_TOPIC_GROUP_NAME)
    public void listenUserUpdate (ConsumerRecord<String, String> record, Acknowledgment acknowledgment) {
        UserToElasticsearchVO userAccount;
        try {
            userAccount = JSON.parseObject(record.value(), UserToElasticsearchVO.class);
        } catch (Exception e) {
            log.error("用户信息反序列化失败, 用户信息: {}", record.value());
            throw new RuntimeException(e);
        }
        UpdateRequest updateRequest = new UpdateRequest(ElasticsearchConstant.USER_INDEX_NAME, userAccount.getId());
        updateRequest.doc(JSON.toJSONString(userAccount, INDEX_JSON_CONFIG), XContentType.JSON);
        try {
            restHighLevelClient.update(updateRequest, RequestOptions.DEFAULT);
        } catch (Exception e) {
            log.error("用户信息更新至Elasticsearch失败, 用户id: {}", userAccount.getId());
        }
        acknowledgment.acknowledge();
    }
}
