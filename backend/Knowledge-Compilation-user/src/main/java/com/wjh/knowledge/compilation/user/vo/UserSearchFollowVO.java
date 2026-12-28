package com.wjh.knowledge.compilation.user.vo;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class UserSearchFollowVO {

    private List<UserAccount> items;

    private String nextCursor;

    private Boolean hasMore;

    @Data
    @Builder
    public static class UserAccount {
        private String id;
        private String nickname;
        private String avatarUrl;
        private String bio;
        private Boolean isVerified;
    }
}
