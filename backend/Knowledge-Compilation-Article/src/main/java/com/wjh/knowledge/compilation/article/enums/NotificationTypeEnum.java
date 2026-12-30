package com.wjh.knowledge.compilation.article.enums;

public enum NotificationTypeEnum {

    FOLLOW(1, "被关注"),
    COMMENT_REPLY(2, "被回复"),
    COMMENT_LIKE(3, "评论点赞"),
    ARTICLE_LIKE(4, "文章点赞"),
    ARTICLE_FAVORITE(5, "文章收藏"),
    ARTICLE_COMMENT(6, "文章评论"),
    MENTION_COMMENT(7, "提及评论");

    public final int code;
    public final String description;

    NotificationTypeEnum(int code, String description) {
        this.code = code;
        this.description = description;
    }

}
