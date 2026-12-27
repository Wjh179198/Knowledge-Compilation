package com.wjh.knowledge.compilation.article.vo;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class ArticleFavoriteVO {

    private String articleId;

    private Boolean favorited;

    private Integer favoriteCount;
}
