package com.wjh.knowledge.compilation.chat.dto;

import com.wjh.knowledge.compilation.chat.entity.ChatMessage;
import lombok.Value;

@Value
public class SendResult {
    ChatMessage message;
    boolean created;
}
