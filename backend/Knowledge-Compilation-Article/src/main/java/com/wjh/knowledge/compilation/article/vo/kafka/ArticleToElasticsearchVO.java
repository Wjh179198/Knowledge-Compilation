package com.wjh.knowledge.compilation.article.vo.kafka;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ArticleToElasticsearchVO {

    private String id;

    private String authorId;

    private String authorNickname;

    private String title;

    private String summary;

    private String articlePrefix;

    private String publishedAt;

    private String coverImagePath;

    private Long likeCount;

    private Long commentCount;

    private Long favoriteCount;
}
