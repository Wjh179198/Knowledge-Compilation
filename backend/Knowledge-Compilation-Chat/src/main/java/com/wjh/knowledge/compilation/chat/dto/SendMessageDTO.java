package com.wjh.knowledge.compilation.chat.dto;

import lombok.Data;

@Data
public class SendMessageDTO {
    private String receiverId;
    private String clientMsgId;
    private String content;
    private Integer type;
}
