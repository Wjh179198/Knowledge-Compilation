package com.wjh.knowledge.compilation.search.vo;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class UserSearchVO {

    private List<UserAccount> items;

    private Boolean hasMore;

    @Data
    @Builder
    public static class UserAccount {
        private String id;
        private String nickname;
        private String avatarUrl;
        private Boolean isVerified;
        private Long followerCount;
        private Long articleCount;
        private String relationship;
    }
}
