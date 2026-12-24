package com.wjh.knowledge.compilation.article.enums;

public enum ActivityTargetType {

    ARTICLE(1, "文章"),
    COMMENT(2, "评论"),
    USER(3, "用户");

    public final int code;
    public final String description;

    ActivityTargetType(int code, String description) {
        this.code = code;
        this.description = description;
    }
}
