package com.wjh.knowledge.compilation.article.vo;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class CommentDeleteVO {

    private String articleId;

    private String commentId;

    private Long commentCount;
}
