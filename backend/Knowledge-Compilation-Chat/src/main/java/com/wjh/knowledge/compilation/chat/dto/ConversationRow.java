package com.wjh.knowledge.compilation.chat.dto;

import lombok.Data;

@Data
public class ConversationRow {
    private Long conversationId;
    private Long peerId;
    private Long lastMessageId;
    private Integer isTop;
    private Integer unreadCount;
}
