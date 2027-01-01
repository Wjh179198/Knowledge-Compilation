package com.wjh.knowledge.compilation.chat.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.wjh.knowledge.compilation.chat.client.ChatUserClient;
import com.wjh.knowledge.compilation.chat.dto.ChatAccessDTO;
import com.wjh.knowledge.compilation.chat.dto.ConversationRow;
import com.wjh.knowledge.compilation.chat.dto.SendMessageDTO;
import com.wjh.knowledge.compilation.chat.dto.SendResult;
import com.wjh.knowledge.compilation.chat.entity.ChatConversation;
import com.wjh.knowledge.compilation.chat.entity.ChatMessage;
import com.wjh.knowledge.compilation.chat.exception.ChatException;
import com.wjh.knowledge.compilation.chat.mapper.ChatConversationMapper;
import com.wjh.knowledge.compilation.chat.mapper.ChatMessageMapper;
import com.wjh.knowledge.compilation.chat.service.ChatService;
import com.wjh.knowledge.compilation.chat.vo.ConversationPageVO;
import com.wjh.knowledge.compilation.chat.vo.ConversationVO;
import com.wjh.knowledge.compilation.chat.vo.MessagePageVO;
import com.wjh.knowledge.compilation.chat.vo.PeerVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ChatServiceImpl implements ChatService {
    private final ChatConversationMapper conversations;
    private final ChatMessageMapper messages;
    private final ChatUserClient users;
    private final ChatMessageWriter writer;

    @Override
    public ConversationPageVO conversations(long user, int size, String cursor) {
        checkSize(size);
        int top = 1;
        Long before = null;
        if (cursor != null) {
            if (!cursor.matches("[01]:[1-9][0-9]{0,18}")) throw new ChatException(400, "无效的会话游标");
            top = cursor.charAt(0) - '0';
            before = id(cursor.substring(2));
        }

        List<ConversationVO> items = new ArrayList<>();
        while (items.size() <= size) {
            int limit = size + 1 - items.size();
            List<ConversationRow> rows = conversations.recent(user, top, before, limit);
            if (top == 1 && rows.size() < limit) {
                // 从置顶切到普通会话时，普通会话从最新消息开始。
                rows.addAll(conversations.recent(user, 0, null, limit - rows.size()));
            }
            if (rows.isEmpty()) break;
            appendConversations(items, rows);
            if (rows.size() < limit || items.size() > size) break;

            // 仅当用户或消息缺失时，才从已检查的最后一行继续补页。
            ConversationRow tail = rows.get(rows.size() - 1);
            top = tail.getIsTop();
            before = tail.getLastMessageId();
        }

        if (items.size() <= size) return new ConversationPageVO(items, false, null);
        items.remove(size);
        ConversationVO tail = items.get(size - 1);
        String next = (tail.getIsTop() ? "1:" : "0:") + tail.getLastMessage().getId();
        return new ConversationPageVO(items, true, next);
    }

    private void appendConversations(List<ConversationVO> items, List<ConversationRow> rows) {
        List<Long> messageIds = rows.stream().map(ConversationRow::getLastMessageId).collect(Collectors.toList());
        Map<Long, ChatMessage> latest = messages.selectBatchIds(messageIds).stream()
                .collect(Collectors.toMap(ChatMessage::getId, Function.identity()));
        List<Long> peerIds = rows.stream().map(ConversationRow::getPeerId).collect(Collectors.toList());
        Map<Long, PeerVO> profiles = users.profiles(peerIds);
        if (profiles == null) throw new ChatException(503, "用户资料暂时不可用");
        for (ConversationRow row : rows) {
            ChatMessage message = latest.get(row.getLastMessageId());
            PeerVO peer = profiles.get(row.getPeerId());
            if (peer == null || message == null || !row.getConversationId().equals(message.getConversationId())) continue;
            ConversationVO item = new ConversationVO();
            item.setConversationId(row.getConversationId().toString());
            item.setIsTop(row.getIsTop() == 1);
            item.setUnreadCount(row.getUnreadCount());
            item.setLastMessage(message);
            item.setPeer(peer);
            items.add(item);
        }
    }

    @Override
    public MessagePageVO messages(long user, String peerId, int size, String beforeId, String afterId) {
        checkSize(size);
        long peer = peerId(user, peerId);
        if (beforeId != null && afterId != null) throw new ChatException(400, "不能同时指定前后游标");
        Long before = beforeId == null ? null : id(beforeId);
        Long after = afterId == null ? null : ("0".equals(afterId) ? 0L : id(afterId));
        ChatAccessDTO access = access(user, peer);
        PeerVO profile = access.getPeer();
        if (profile == null) throw new ChatException(404, "用户不存在");
        boolean canSend = access.getCanSend();
        ChatConversation conversation = conversations.findPair(Math.min(user, peer), Math.max(user, peer), false);
        if (conversation == null) {
            return new MessagePageVO(null, profile, canSend, Collections.emptyList(), false);
        }

        List<ChatMessage> items = messages.selectPage(new Page<>(1, size + 1, false),
                Wrappers.<ChatMessage>lambdaQuery()
                        .eq(ChatMessage::getConversationId, conversation.getId())
                        .lt(before != null, ChatMessage::getId, before)
                        .gt(after != null, ChatMessage::getId, after)
                        .orderBy(true, after != null, ChatMessage::getId)).getRecords();
        boolean more = items.size() > size;
        if (more) items.remove(size);
        if (after == null) Collections.reverse(items);
        return new MessagePageVO(conversation.getId().toString(), profile, canSend, items, more);
    }

    @Override
    public SendResult send(long sender, SendMessageDTO command) {
        if (command == null || !Integer.valueOf(1).equals(command.getType())) {
            throw new ChatException(400, "仅支持文本私信");
        }
        long receiver = peerId(sender, command.getReceiverId());
        String key = command.getClientMsgId();
        String text = command.getContent() == null ? "" : command.getContent().replaceAll("(?U)^\\s+|\\s+$", "");
        if (key == null || key.trim().isEmpty() || key.length() > 64 ||
                text.isEmpty() || text.codePointCount(0, text.length()) > 2000) {
            throw new ChatException(400, "消息内容或客户端消息 ID 无效");
        }
        ChatAccessDTO access = access(sender, receiver);
        if (access.getPeer() == null || !access.getCanSend()) {
            throw new ChatException(403, "双方账号正常且互关后才能发送私信");
        }
        return writer.save(sender, receiver, key, text);
    }

    private ChatAccessDTO access(long user, long peer) {
        ChatAccessDTO result = users.access(user, peer);
        if (result == null || result.getCanSend() == null
                || (result.getPeer() != null && !Long.toString(peer).equals(result.getPeer().getId()))) {
            throw new ChatException(503, "用户服务返回的私聊信息无效");
        }
        return result;
    }

    private static long peerId(long user, String value) {
        long peer = id(value);
        if (peer == user) throw new ChatException(400, "不能与自己私聊");
        return peer;
    }

    private static long id(String value) {
        if (value != null && value.matches("[1-9][0-9]{0,18}")) {
            try {
                return Long.parseLong(value);
            } catch (NumberFormatException ignored) {
                // 19 位十进制数仍可能超出 BIGINT 上限。
            }
        }
        throw new ChatException(400, "用户 ID 或消息游标无效");
    }

    private static void checkSize(int size) {
        if (size < 1 || size > 100) throw new ChatException(400, "分页大小须在 1 到 100 之间");
    }
}
