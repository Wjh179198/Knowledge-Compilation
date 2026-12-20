package com.wjh.knowledge.compilation.user.vo;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
public class UserActivityVO {

    private List<UserActivityVO.Item> items;

    private Boolean hasMore;

    private String nextCursor;

    @Data
    @Builder
    public static class Item {

        private String id;

        private Integer actionType;

        private Integer targetType;

        private String targetId;

        private UserAccountVO targetUser;

        private Long articleId;

        private String targetTitleSnapshot;

        private String contentExcerptSnapshot;

        private LocalDateTime createdAt;
    }
}
