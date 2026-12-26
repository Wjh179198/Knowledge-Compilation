package com.wjh.knowledge.compilation.article.vo;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class PostCommentVO {

    private ArticleCommentVO comment;

    private Long commentCount;
}
