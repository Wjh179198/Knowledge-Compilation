package com.wjh.knowledge.compilation.article.service;

import com.wjh.knowledge.compilation.article.dto.ArticlePublishDTO;
import com.wjh.knowledge.compilation.article.vo.ArticleSearchVO;
import com.wjh.knowledge.compilation.article.vo.client.ArticleVO;

import java.util.List;

public interface ArticleService {

    String publishArticle(ArticlePublishDTO articlePublishDTO);

    List<ArticleVO> getArticleIdsByUserId(String userId, int size, Long beforeId, boolean recent);

    ArticleSearchVO searchArticles(String keyword, Integer page, Integer size);

    ArticleSearchVO listArticles(Integer page, Integer size);
}
