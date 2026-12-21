package com.wjh.knowledge.compilation.article.dto;

import lombok.Data;

import java.util.List;

@Data
public class ArticleAudiencePage {
    private Boolean verified;
    private List<Follower> followers;
    private Long nextCursor;

    @Data
    public static class Follower {
        private Long id;
        private Boolean mutual;
    }
}
