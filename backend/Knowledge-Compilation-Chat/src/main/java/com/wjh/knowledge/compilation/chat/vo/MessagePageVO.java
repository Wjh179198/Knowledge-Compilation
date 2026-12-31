package com.wjh.knowledge.compilation.chat.vo;

import com.wjh.knowledge.compilation.chat.entity.ChatMessage;
import lombok.Value;
import java.util.List;

@Value
public class MessagePageVO {
    String conversationId;
    PeerVO peer;
    boolean canSend;
    List<ChatMessage> items;
    boolean hasMore;
}
