package com.wjh.knowledge.compilation.article.vo;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class ArticleCommentVO {

    private String id;

    private String articleId;

    private String authorId;

    private String authorNickname;

    private String authorAvatarUrl;

    private String content;

    private String createdAt;

    private String parentCommentId;

    private String rootCommentId;

    private String replyToUserId;

    private String replyToNickname;

    private Integer replyCount;
}
