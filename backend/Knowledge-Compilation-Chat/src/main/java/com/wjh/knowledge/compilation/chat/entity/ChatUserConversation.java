package com.wjh.knowledge.compilation.chat.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

// 联合主键为 (user_id, conversation_id)，查询和更新均使用条件构造器。
@Data
@TableName("chat_user_conversation")
public class ChatUserConversation {
    private Long userId;
    private Long conversationId;
    private Integer unreadCount;
    private Integer isTop;
}
