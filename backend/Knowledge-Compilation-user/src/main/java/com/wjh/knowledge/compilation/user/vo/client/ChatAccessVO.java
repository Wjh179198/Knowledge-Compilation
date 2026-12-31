package com.wjh.knowledge.compilation.user.vo.client;

import lombok.Value;

@Value
public class ChatAccessVO {
    ChatPeerVO peer;
    boolean canSend;
}
