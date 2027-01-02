package com.wjh.knowledge.compilation.article.vo;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class ArticleHistoryVO {

    private String id;

    private String authorId;

    private String authorNickname;

    private String title;

    private String summary;

    private String articlePrefix;

    private String publishedAt;

    private String viewedAt;

    private String coverImagePath;

    private Long likeCount;

    private Long commentCount;

    private Long favoriteCount;
}
