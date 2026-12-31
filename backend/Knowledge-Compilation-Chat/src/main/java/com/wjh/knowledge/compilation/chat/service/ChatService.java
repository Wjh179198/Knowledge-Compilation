package com.wjh.knowledge.compilation.chat.service;

import com.wjh.knowledge.compilation.chat.dto.SendMessageDTO;
import com.wjh.knowledge.compilation.chat.dto.SendResult;
import com.wjh.knowledge.compilation.chat.vo.ConversationPageVO;
import com.wjh.knowledge.compilation.chat.vo.MessagePageVO;

public interface ChatService {
    ConversationPageVO conversations(long user, int size, String cursor);
    MessagePageVO messages(long user, String peerId, int size, String beforeId, String afterId);
    SendResult send(long sender, SendMessageDTO command);
}
