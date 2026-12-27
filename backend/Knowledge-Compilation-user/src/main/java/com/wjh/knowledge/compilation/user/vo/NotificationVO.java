package com.wjh.knowledge.compilation.user.vo;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class NotificationVO {

    private String id;

    private String eventId;

    private Integer notificationType;

    private String actorUserId;

    private String actorNickname;

    private String actorAvatarUrl;

    private String articleId;

    private String targetTitleSnapshot;

    private String contentExcerptSnapshot;

    private String readAt;

    private String createdAt;
}
