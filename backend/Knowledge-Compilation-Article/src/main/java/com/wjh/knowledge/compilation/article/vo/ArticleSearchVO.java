package com.wjh.knowledge.compilation.article.vo;

import com.wjh.knowledge.compilation.article.vo.kafka.ArticleToElasticsearchVO;
import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class ArticleSearchVO {

    private List<ArticleToElasticsearchVO> items;

    private Boolean hasMore;
}
