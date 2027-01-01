package com.wjh.knowledge.compilation.chat.vo;

import com.wjh.knowledge.compilation.chat.entity.ChatMessage;
import lombok.Data;

@Data
public class ConversationVO {
    private String conversationId;
    private Boolean isTop;
    private Integer unreadCount;
    private PeerVO peer;
    private ChatMessage lastMessage;
}
