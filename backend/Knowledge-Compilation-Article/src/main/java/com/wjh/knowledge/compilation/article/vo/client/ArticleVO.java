package com.wjh.knowledge.compilation.article.vo.client;

import lombok.Builder;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

@Data
@Builder
public class ArticleVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private String articleId;

    private LocalDateTime publishTime;
}
