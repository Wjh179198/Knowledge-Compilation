package com.wjh.knowledge.compilation.article.vo;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class ArticleHistoryFeed {

    private List<ArticleHistoryVO> items;

    private Boolean hasMore;

    private String nextCursor;
}
