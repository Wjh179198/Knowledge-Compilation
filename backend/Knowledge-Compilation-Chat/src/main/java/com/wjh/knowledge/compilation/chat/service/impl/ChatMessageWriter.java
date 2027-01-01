package com.wjh.knowledge.compilation.chat.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wjh.knowledge.compilation.chat.dto.SendResult;
import com.wjh.knowledge.compilation.chat.entity.ChatConversation;
import com.wjh.knowledge.compilation.chat.entity.ChatMessage;
import com.wjh.knowledge.compilation.chat.entity.ChatUserConversation;
import com.wjh.knowledge.compilation.chat.exception.ChatException;
import com.wjh.knowledge.compilation.chat.mapper.ChatConversationMapper;
import com.wjh.knowledge.compilation.chat.mapper.ChatMessageMapper;
import com.wjh.knowledge.compilation.chat.mapper.ChatUserConversationMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 用户服务确认可以发信后才开启本地事务，避免等待 RPC 时占用数据库连接。 */
@Service
@RequiredArgsConstructor
public class ChatMessageWriter {
    private final ChatConversationMapper conversations;
    private final ChatMessageMapper messages;
    private final ChatUserConversationMapper members;

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public SendResult save(long sender, long receiver, String key, String text) {
        long low = Math.min(sender, receiver);
        long high = Math.max(sender, receiver);
        long conversation = lockOrCreate(low, high);
        ensureMembers(conversation, low, high);
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversation);
        message.setSenderId(sender);
        message.setReceiverId(receiver);
        message.setClientMsgId(key);
        message.setContent(text);
        message.setType(1);
        try {
            messages.insert(message);
        } catch (DuplicateKeyException duplicate) {
            // 并发重试按唯一键回查已提交的原消息，不能重复广播或覆盖最新消息。
            ChatMessage prior = messages.selectOne(Wrappers.<ChatMessage>lambdaQuery()
                    .eq(ChatMessage::getSenderId, sender).eq(ChatMessage::getClientMsgId, key));
            if (prior == null) throw duplicate;
            if (prior.getReceiverId() != receiver || !key.equals(prior.getClientMsgId())
                    || !text.equals(prior.getContent()) || !message.getType().equals(prior.getType())) {
                throw new ChatException(409, "客户端消息 ID 已用于其他消息");
            }
            return new SendResult(prior, false);
        }
        ChatMessage saved = messages.selectById(message.getId());
        conversations.update(null, Wrappers.<ChatConversation>lambdaUpdate()
                .eq(ChatConversation::getId, conversation)
                .and(q -> q.isNull(ChatConversation::getLastMessageId)
                        .or().lt(ChatConversation::getLastMessageId, saved.getId()))
                .set(ChatConversation::getLastMessageId, saved.getId())
                .set(ChatConversation::getUpdateTime, saved.getCreateTime()));
        // 只有首次插入成功才累加接收方的未读数，重复请求已在上面返回。
        int updated = members.update(null, Wrappers.<ChatUserConversation>lambdaUpdate()
                .eq(ChatUserConversation::getUserId, receiver)
                .eq(ChatUserConversation::getConversationId, conversation)
                .setSql("unread_count = COALESCE(unread_count, 0) + 1"));
        if (updated != 1) throw new ChatException(503, "未能更新接收方会话");
        return new SendResult(saved, true);
    }

    private long lockOrCreate(long low, long high) {
        ChatConversation row = conversations.findPair(low, high, true);
        if (row != null) return row.getId();

        ChatConversation created = new ChatConversation();
        created.setUserMinId(low);
        created.setUserMaxId(high);
        try {
            conversations.insert(created);
            return created.getId();
        } catch (DuplicateKeyException concurrent) {
            // 双方首次同时发信时由 uk_users 仲裁，等待获胜事务提交后锁定同一行。
            ChatConversation existing = conversations.findPair(low, high, true);
            if (existing == null) throw concurrent;
            return existing.getId();
        }
    }

    private void ensureMembers(long conversation, long low, long high) {
        List<ChatUserConversation> existing = members.selectList(Wrappers.<ChatUserConversation>lambdaQuery()
                .select(ChatUserConversation::getUserId)
                .in(ChatUserConversation::getUserId, low, high)
                .eq(ChatUserConversation::getConversationId, conversation));
        for (long user : new long[]{low, high}) {
            if (existing.stream().anyMatch(row -> row.getUserId() == user)) continue;
            ChatUserConversation member = new ChatUserConversation();
            member.setConversationId(conversation);
            member.setUserId(user);
            members.insert(member);
        }
    }
}
