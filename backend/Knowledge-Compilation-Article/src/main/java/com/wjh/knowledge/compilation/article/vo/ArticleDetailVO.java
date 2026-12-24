package com.wjh.knowledge.compilation.article.vo;

import lombok.*;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ArticleDetailVO {
    private String id;
    private String authorId;
    private String authorNickname;
    private String authorAvatarUrl;
    private String title;
    private String summary;
    private String publishedAt;
    private String coverImagePath;
    private String body;
    private List<BodyImage> bodyImages;
    private Long viewCount;
    private Long likeCount;
    private Long favoriteCount;
    private Long commentCount;

    @Builder
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BodyImage {
        int afterLine;
        int sortOrder;
        String imagePath;
    }
}
