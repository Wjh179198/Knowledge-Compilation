package com.wjh.knowledge.compilation.chat.controller;

import com.wjh.knowledge.compilation.chat.result.Result;
import com.wjh.knowledge.compilation.chat.service.ChatAuthService;
import com.wjh.knowledge.compilation.chat.service.ChatService;
import com.wjh.knowledge.compilation.chat.vo.ConversationPageVO;
import com.wjh.knowledge.compilation.chat.vo.MessagePageVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/knowledge/compilation/user/chat")
@RequiredArgsConstructor
public class ChatController {
    private final ChatService chat;
    private final ChatAuthService auth;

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
