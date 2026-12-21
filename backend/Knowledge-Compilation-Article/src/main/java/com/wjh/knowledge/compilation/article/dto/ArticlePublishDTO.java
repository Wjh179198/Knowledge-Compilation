package com.wjh.knowledge.compilation.article.dto;

import lombok.Data;

import java.util.List;

@Data
public class ArticlePublishDTO {

    private String title;

    private String summary;

    private String body;

    private String coverImagePath;

    private List<BodyImage> bodyImages;

    @Data
    public static class BodyImage {
        private Integer afterLine;

        private Integer sortOrder;

        private String imagePath;
    }
}
