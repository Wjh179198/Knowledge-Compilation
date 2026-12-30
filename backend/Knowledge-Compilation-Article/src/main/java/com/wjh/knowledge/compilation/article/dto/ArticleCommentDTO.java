package com.wjh.knowledge.compilation.article.dto;

import lombok.Data;

import java.util.List;

@Data
public class ArticleCommentDTO {

    private String content;

    private String parentCommentId; // 父评论ID

    private List<Mentions> mentions;

    @Data
    public static class Mentions {

        private String userId;

        private Integer start;

        private Integer end;
    }
}
