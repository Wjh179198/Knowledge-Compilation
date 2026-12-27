package com.wjh.knowledge.compilation.article.vo;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class ArticleLikeVO {

    private String articleId;

    private Boolean liked;

    private Integer likeCount;
}
