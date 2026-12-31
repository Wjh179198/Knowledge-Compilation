package com.wjh.knowledge.compilation.chat.client;

import com.wjh.knowledge.compilation.chat.dto.ChatAccessDTO;
import com.wjh.knowledge.compilation.chat.vo.PeerVO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@FeignClient(name = "Knowledge-Compilation-User", url = "${chat.user-service-url:}")
public interface ChatUserClient {
    @PostMapping("/internal/users/chat/profiles")
    Map<Long, PeerVO> profiles(@RequestBody List<Long> userIds);

    @GetMapping("/internal/users/chat/{userId}/peers/{peerId}")
    ChatAccessDTO access(@PathVariable("userId") long userId, @PathVariable("peerId") long peerId);
}
