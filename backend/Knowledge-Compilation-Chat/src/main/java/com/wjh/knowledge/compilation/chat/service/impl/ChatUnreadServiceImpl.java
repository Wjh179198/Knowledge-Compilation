package com.wjh.knowledge.compilation.chat.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wjh.knowledge.compilation.chat.dto.ChatUnreadChanged;
import com.wjh.knowledge.compilation.chat.entity.ChatUserConversation;
import com.wjh.knowledge.compilation.chat.exception.ChatException;
import com.wjh.knowledge.compilation.chat.mapper.ChatUserConversationMapper;
import com.wjh.knowledge.compilation.chat.service.ChatUnreadService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ChatUnreadServiceImpl implements ChatUnreadService {
    private final ChatUserConversationMapper members;
    private final ApplicationEventPublisher events;

    @Override
    public long total(long userId) {
        return members.totalUnread(userId);
    }

    @Override
    public int count(long userId, long conversationId) {
        if (conversationId <= 0) throw new ChatException(400, "会话 ID 无效");
        ChatUserConversation member = members.selectOne(Wrappers.<ChatUserConversation>lambdaQuery()
                .eq(ChatUserConversation::getUserId, userId)
                .eq(ChatUserConversation::getConversationId, conversationId));
        if (member == null) throw new ChatException(404, "会话不存在");
        return member.getUnreadCount() == null ? 0 : member.getUnreadCount();
    }

    @Override
    @Transactional
    public int clear(long userId, long conversationId) {
        if (conversationId <= 0) throw new ChatException(400, "会话 ID 无效");
        int updated = members.update(null, Wrappers.<ChatUserConversation>lambdaUpdate()
                .eq(ChatUserConversation::getUserId, userId)
                .eq(ChatUserConversation::getConversationId, conversationId)
                .gt(ChatUserConversation::getUnreadCount, 0)
                .set(ChatUserConversation::getUnreadCount, 0));
        // 未更新时区分已清零和无权访问，避免重复推送。
        if (updated == 0) return count(userId, conversationId);
        events.publishEvent(new ChatUnreadChanged(userId, conversationId));
        return 0;
    }
}
