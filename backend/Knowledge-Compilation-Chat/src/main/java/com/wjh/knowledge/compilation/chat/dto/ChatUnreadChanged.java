package com.wjh.knowledge.compilation.chat.dto;

import lombok.Value;

@Value
public class ChatUnreadChanged {
    long userId;
    long conversationId;
}
