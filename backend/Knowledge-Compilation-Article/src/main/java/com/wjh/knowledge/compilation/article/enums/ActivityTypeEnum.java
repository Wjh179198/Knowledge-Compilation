package com.wjh.knowledge.compilation.article.enums;

public enum ActivityTypeEnum {

    ARTICLE_PUBLISH(1, "文章发布"),
    ARTICLE_LIKE(2, "文章点赞"),
    ARTICLE_COLLECT(3, "文章收藏"),
    ARTICLE_COMMENT(4, "文章评论"),
    REPLY(5, "回复"),
    COMMENT_LIKE(6, "评论点赞"),
    USER_FOLLOW(7, "关注");

    public final int code;
    public final String description;

    ActivityTypeEnum(int code, String description) {
        this.code = code;
        this.description = description;
    }
}
