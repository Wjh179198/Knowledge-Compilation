package com.wjh.knowledge.compilation.article.vo;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class ArticleReactionVO {

    private String articleId;

    private Boolean liked;

    private Long likeCount;

    private Boolean favorited;

    private Long favoriteCount;
}
