package com.wjh.knowledge.compilation.user.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wjh.knowledge.compilation.user.entity.UserAccount;
import com.wjh.knowledge.compilation.user.entity.UserFollow;
import com.wjh.knowledge.compilation.user.mapper.UserAccountMapper;
import com.wjh.knowledge.compilation.user.mapper.UserFollowMapper;
import com.wjh.knowledge.compilation.user.service.ChatUserService;
import com.wjh.knowledge.compilation.user.vo.client.ChatAccessVO;
import com.wjh.knowledge.compilation.user.vo.client.ChatPeerVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ChatUserServiceImpl implements ChatUserService {
    private final UserAccountMapper accounts;
    private final UserFollowMapper follows;

    @Override
    public Map<Long, ChatPeerVO> profiles(List<Long> userIds) {
        return accounts.selectList(Wrappers.<UserAccount>lambdaQuery()
                .select(UserAccount::getId, UserAccount::getNickname, UserAccount::getAvatarUrl, UserAccount::getIsVerified)
                .in(UserAccount::getId, userIds))
                .stream().collect(Collectors.toMap(UserAccount::getId, ChatPeerVO::from));
    }

    @Override
    @Transactional(readOnly = true)
    public ChatAccessVO access(long userId, long peerId) {
        List<UserAccount> pair = accounts.selectList(Wrappers.<UserAccount>lambdaQuery()
                .select(UserAccount::getId, UserAccount::getNickname, UserAccount::getAvatarUrl,
                        UserAccount::getIsVerified, UserAccount::getAccountStatus)
                .in(UserAccount::getId, userId, peerId));
        ChatPeerVO peer = pair.stream().filter(account -> account.getId() == peerId)
                .map(ChatPeerVO::from).findFirst().orElse(null);
        boolean active = pair.size() == 2 && pair.stream()
                .allMatch(account -> Integer.valueOf(1).equals(account.getAccountStatus()));
        // 解除互关后仍返回对方公开资料，供 Chat 展示只读历史。
        return new ChatAccessVO(peer, active && mutual(userId, peerId));
    }

    private boolean mutual(long user, long peer) {
        // user_follow 的 (follower_id, followee_id) 唯一，两个方向各有一条才是互关。
        return follows.selectCount(Wrappers.<UserFollow>lambdaQuery()
                .and(q -> q.eq(UserFollow::getFollowerId, user).eq(UserFollow::getFolloweeId, peer))
                .or(q -> q.eq(UserFollow::getFollowerId, peer).eq(UserFollow::getFolloweeId, user))) == 2;
    }
}
