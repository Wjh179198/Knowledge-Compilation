package com.wjh.knowledge.compilation.article.vo;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class CommentFeedVO {

    private List<ArticleCommentVO> items;

    private Boolean hasMore;

    private String nextCursor;
}
