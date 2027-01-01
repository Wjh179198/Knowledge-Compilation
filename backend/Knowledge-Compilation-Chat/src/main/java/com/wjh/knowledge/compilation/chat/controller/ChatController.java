package com.wjh.knowledge.compilation.chat.controller;

import com.wjh.knowledge.compilation.chat.result.Result;
import com.wjh.knowledge.compilation.chat.service.ChatAuthService;
import com.wjh.knowledge.compilation.chat.service.ChatService;
import com.wjh.knowledge.compilation.chat.service.ChatUnreadService;
import com.wjh.knowledge.compilation.chat.vo.ConversationPageVO;
import com.wjh.knowledge.compilation.chat.vo.MessagePageVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Collections;
import java.util.Map;

@RestController
@RequestMapping("/knowledge/compilation/user/chat")
@RequiredArgsConstructor
public class ChatController {
    private final ChatService chat;
    private final ChatAuthService auth;
    private final ChatUnreadService unread;

    @GetMapping("/unread-count")
    public Result<Map<String, Long>> totalUnread(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        long count = unread.total(auth.httpUser(authorization));
        return Result.success(Collections.singletonMap("unreadCount", count));
    }

    @GetMapping("/conversations/{conversationId}/unread-count")
    public Result<Map<String, Integer>> conversationUnread(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable("conversationId") long conversationId) {
        int count = unread.count(auth.httpUser(authorization), conversationId);
        return Result.success(Collections.singletonMap("unreadCount", count));
    }

    @PutMapping("/conversations/{conversationId}/read")
    public Result<Map<String, Integer>> clearUnread(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable("conversationId") long conversationId) {
        int count = unread.clear(auth.httpUser(authorization), conversationId);
        return Result.success(Collections.singletonMap("unreadCount", count));
    }

    @GetMapping("/conversations")
    public Result<ConversationPageVO> conversations(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestParam(value = "size", defaultValue = "20") int size,
            @RequestParam(value = "cursor", required = false) String cursor) {
        return Result.success(chat.conversations(auth.httpUser(authorization), size, cursor));
    }

    @GetMapping("/peers/{peerId}/messages")
    public Result<MessagePageVO> messages(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable("peerId") String peerId,
            @RequestParam(value = "size", defaultValue = "30") int size,
            @RequestParam(value = "beforeId", required = false) String before,
            @RequestParam(value = "afterId", required = false) String after) {
        return Result.success(chat.messages(auth.httpUser(authorization), peerId, size, before, after));
    }
}
