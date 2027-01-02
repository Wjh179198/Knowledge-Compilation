package com.wjh.knowledge.compilation.article.service;

import com.wjh.knowledge.compilation.article.dto.ArticleCommentDTO;
import com.wjh.knowledge.compilation.article.dto.ArticlePublishDTO;
import com.wjh.knowledge.compilation.article.vo.*;
import com.wjh.knowledge.compilation.article.vo.client.ArticleVO;

import java.io.IOException;
import java.util.List;

public interface ArticleService {

    ArticleDetailVO getArticleDetail(long id);

    String publishArticle(ArticlePublishDTO articlePublishDTO);

    List<ArticleVO> getArticleIdsByUserId(String userId, int size, Long beforeId, boolean recent);

    ArticleSearchVO searchArticles(String keyword, Integer page, Integer size);

    ArticleSearchVO listArticles(Integer page, Integer size);

    ArticleFeedVO getArticleFeed(Integer size, String cursor) throws IOException;

    ArticleFeedVO getArticleFeedByAuthor(Long authorId, Integer size, String cursor) throws IOException;

    PostCommentVO postComment(Long articleId, ArticleCommentDTO articleCommentDTO);

    CommentFeedVO getArticleComments(Long articleId, Integer size, String cursor, Long rootCommentId);

    ArticleLikeVO likeArticle(Long articleId);

    ArticleLikeVO unlikeArticle(Long articleId);

    ArticleFavoriteVO favoriteArticle(Long articleId);

    ArticleFavoriteVO unfavoriteArticle(Long articleId);

    ArticleReactionVO getArticleReactions(Long articleId);

    ArticleFeedVO getArticleCollections(Long userId, Integer size, String cursor) throws IOException;

    ArticleFeedVO getArticleLikedArticles(Long userId, Integer size, String cursor) throws IOException;

    void deleteArticle(Long articleId);

    CommentDeleteVO deleteComment(Long articleId, Long commentId);

    void updateArticle(Long id, ArticlePublishDTO articleUpdateDTO);

    ArticleHistoryFeed getArticleHistory(Integer size, String cursor);
}
