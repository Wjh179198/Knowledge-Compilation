package com.wjh.knowledge.compilation.user.controller;

import com.wjh.knowledge.compilation.user.service.ChatUserService;
import com.wjh.knowledge.compilation.user.vo.client.ChatAccessVO;
import com.wjh.knowledge.compilation.user.vo.client.ChatPeerVO;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

/** 仅供 Chat 经服务发现调用，不在公开网关注册。 */
@RestController
@RequestMapping("/internal/users/chat")
@RequiredArgsConstructor
public class ChatUserController {
    private final ChatUserService service;

    @PostMapping("/profiles")
    public Map<Long, ChatPeerVO> profiles(@RequestBody List<Long> userIds) {
        // 会话页最多 100 条，额外一条用于判断 hasMore。
        if (userIds.isEmpty() || userIds.size() > 101 || userIds.stream().anyMatch(id -> id == null || id <= 0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "用户 ID 列表无效");
        }
        return service.profiles(userIds);
    }

    @GetMapping("/{userId}/peers/{peerId}")
    public ChatAccessVO access(@PathVariable("userId") long userId, @PathVariable("peerId") long peerId) {
        if (userId <= 0 || peerId <= 0 || userId == peerId) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "私聊双方 ID 无效");
        }
        return service.access(userId, peerId);
    }
}
