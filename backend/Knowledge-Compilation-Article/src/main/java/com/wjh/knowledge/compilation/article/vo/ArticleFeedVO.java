package com.wjh.knowledge.compilation.article.vo;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ArticleFeedVO extends ArticleSearchVO {

    private String nextCursor;
}
