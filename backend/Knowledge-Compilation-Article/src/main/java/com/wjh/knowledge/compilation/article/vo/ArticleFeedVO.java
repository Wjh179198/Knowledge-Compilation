package com.wjh.knowledge.compilation.article.vo;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ArticleFeedVO extends ArticleSearchVO {

    private String nextCursor;
}
