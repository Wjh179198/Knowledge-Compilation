package com.wjh.knowledge.compilation.article.dto;

import lombok.Data;

@Data
public class ArticleCommentDTO {

    private String content;

    private String parentCommentId; // 父评论ID
}
