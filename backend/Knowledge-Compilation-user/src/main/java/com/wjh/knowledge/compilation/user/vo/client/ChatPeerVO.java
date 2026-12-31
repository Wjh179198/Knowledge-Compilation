package com.wjh.knowledge.compilation.user.vo.client;

import com.wjh.knowledge.compilation.user.entity.UserAccount;
import lombok.Value;

@Value
public class ChatPeerVO {
    String id;
    String nickname;
    String avatarUrl;
    Boolean isVerified;

    public static ChatPeerVO from(UserAccount account) {
        return new ChatPeerVO(account.getId().toString(), account.getNickname(),
                account.getAvatarUrl(), Integer.valueOf(1).equals(account.getIsVerified()));
    }
}
