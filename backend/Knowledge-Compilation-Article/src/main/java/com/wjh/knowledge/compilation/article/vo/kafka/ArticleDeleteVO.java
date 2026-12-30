package com.wjh.knowledge.compilation.article.vo.kafka;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ArticleDeleteVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private String authorId;

    private String articleId;

    private Boolean isVerified;
}
