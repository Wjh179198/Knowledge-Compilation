package com.wjh.knowledge.compilation.user.service;

import com.wjh.knowledge.compilation.user.vo.client.ChatAccessVO;
import com.wjh.knowledge.compilation.user.vo.client.ChatPeerVO;

import java.util.List;
import java.util.Map;

public interface ChatUserService {
    Map<Long, ChatPeerVO> profiles(List<Long> userIds);
    ChatAccessVO access(long userId, long peerId);
}
