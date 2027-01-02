package com.wjh.knowledge.compilation.article.controller;

import com.wjh.knowledge.compilation.article.context.UserContext;
import com.wjh.knowledge.compilation.article.dto.ArticleCommentDTO;
import com.wjh.knowledge.compilation.article.dto.ArticlePublishDTO;
import com.wjh.knowledge.compilation.article.result.Result;
import com.wjh.knowledge.compilation.article.service.ArticleService;
import com.wjh.knowledge.compilation.article.vo.*;
import org.springframework.http.ResponseEntity;
import com.wjh.knowledge.compilation.article.vo.client.ArticleVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("knowledge/compilation/article")
public class ArticleController {

    @Autowired
    private ArticleService articleService;

    /**
     * 根据ID获取文章详情
     * @param id 文章ID
     * @return 文章详情
     */
    @GetMapping("/{id:[1-9][0-9]*}")
    public ResponseEntity<Result<ArticleDetailVO>> getArticleDetail(@PathVariable("id") long id) {
        try {
            ArticleDetailVO detail = articleService.getArticleDetail(id);
            if (detail == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Result.error("文章不存在或已下架", 404));
            }
            return ResponseEntity.ok(Result.success(detail, "获取文章详情成功"));
        } catch (RuntimeException e) {
            log.error("获取文章详情失败 id={}", id, e);
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Result.error("文章暂时无法加载，请稍后重试", 503));
        }
    }

    /**
     * 发表文章
     * @param articlePublishDTO 文章发布信息
     * @return 文章ID
     */
    @PostMapping({"", "/publish"})
    public Result<Map<String, String>> publishArticle (@RequestBody ArticlePublishDTO articlePublishDTO) {
        if (UserContext.getUserContext() == null) {
            return Result.error("登录状态已失效，请重新登录", HttpStatus.UNAUTHORIZED.value());
        }
        String articleId;
        try {
            articleId = articleService.publishArticle(articlePublishDTO);
        } catch (RuntimeException e) {
            return Result.error(e.getMessage(), HttpStatus.BAD_REQUEST.value());
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR.value());
        }
        return Result.success(Collections.singletonMap("id", articleId), "发表成功");
    }

    @PutMapping("/{id}")
    public Result<Map<String, String>> updateArticle (@PathVariable Long id, @RequestBody ArticlePublishDTO articleUpdateDTO) {
        if (UserContext.getUserContext() == null) {
            return Result.error("登录状态已失效，请重新登录", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            articleService.updateArticle(id, articleUpdateDTO);
            return Result.success(Collections.singletonMap("id", id.toString()), "更新成功");
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage(), HttpStatus.BAD_REQUEST.value());
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR.value());
        }
    }

    /**
     * 根据用户ID获取文章ID列表
      * @param userId 用户ID
      * @param size 每页大小
      * @param beforeId 前一篇文章ID
      * @param recent 是否获取最近的文章
     * @return 文章ID列表
     */
    @GetMapping("/{userId}/articleIds")
    public Result<List<ArticleVO>> getArticleIdsByUserId(@PathVariable("userId") String userId,
            @RequestParam(value = "size", defaultValue = "20") int size,
            @RequestParam(value = "beforeId", required = false) Long beforeId,
            @RequestParam(value = "recent", defaultValue = "true") boolean recent) {
        if (size < 1 || size > 500 || (beforeId != null && (recent || beforeId <= 0))) {
            return Result.error("文章分页参数无效", HttpStatus.BAD_REQUEST.value());
        }
        try {
            List<ArticleVO> articles = articleService.getArticleIdsByUserId(userId, size, beforeId, recent);
            return Result.success(articles, "获取成功");
        } catch (Exception e) {
            return Result.error(e.getMessage(), HttpStatus.INTERNAL_SERVER_ERROR.value());
        }
    }

    /**
     * 获取首页文章列表
     * @param page 页码
     * @param size 页大小
     * @return 文章列表
     */
    @PostMapping("/list")
    public Result<ArticleSearchVO> listArticles(@RequestParam Integer page, @RequestParam Integer size) {
        try {
            return Result.success(articleService.listArticles(page, size), "获取文章列表成功");
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage(), HttpStatus.BAD_REQUEST.value());
        } catch (RuntimeException e) {
            return Result.error("获取文章列表失败，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR.value());
        }
    }

    /**
     * 搜索文章
     * @param keyword 关键字
     * @param page 页码
     * @param size 页大小
     * @return 搜索结果
     */
    @PostMapping("/search")
    public Result<ArticleSearchVO> searchArticles(@RequestParam String keyword, @RequestParam Integer page, @RequestParam Integer size) {
        if (UserContext.getUserContext() == null) {
            return Result.error("登录状态已失效，请重新登录", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            ArticleSearchVO articleSearchVO = articleService.searchArticles(keyword, page, size);
            return Result.success(articleSearchVO, "搜索成功");
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage(), HttpStatus.BAD_REQUEST.value());
        } catch (RuntimeException e) {
            return Result.error(e.getMessage(), HttpStatus.INTERNAL_SERVER_ERROR.value());
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR.value());
        }
    }

    /**
     * 获取关注文章
     * @param size 页大小
     * @param cursor 游标
     * @return 关注文章
     */
    @PostMapping("/feed")
    public Result<ArticleFeedVO> getArticleFeed(@RequestParam Integer size,
                                                @RequestParam(required = false) String cursor) {
        if (UserContext.getUserContext() == null) {
            return Result.error("请先登录", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            return Result.success(articleService.getArticleFeed(size, cursor), "获取关注文章成功");
        } catch (IllegalArgumentException e) {
            return Result.error("页大小或游标无效", HttpStatus.BAD_REQUEST.value());
        } catch (IOException | RuntimeException e) {
            log.error("获取关注文章失败", e);
            return Result.error("关注文章暂不可用，请稍后重试", HttpStatus.SERVICE_UNAVAILABLE.value());
        }
    }

    /**
     * 获取作者文章列表
     * @param authorId 作者ID
     * @param size 页大小
     * @param cursor 游标
     * @return 作者文章列表
     */
    @GetMapping("/author/{authorId}")
    public Result<ArticleFeedVO> getArticleFeedByAuthor(@PathVariable("authorId") Long authorId,
                                                        @RequestParam Integer size,
                                                        @RequestParam(required = false) String cursor) {
        if (UserContext.getUserContext() == null) {
            return Result.error("请先登录", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            return Result.success(articleService.getArticleFeedByAuthor(authorId, size, cursor), "获取作者文章成功");
        } catch (IllegalArgumentException e) {
            return Result.error("作者文章分页参数无效", HttpStatus.BAD_REQUEST.value());
        } catch (IOException | RuntimeException e) {
            log.error("获取作者文章失败", e);
            return Result.error("获取作者文章失败，请稍后重试", HttpStatus.SERVICE_UNAVAILABLE.value());
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR.value());
        }
    }

    /**
     * 发表评论
     * @param articleId 文章ID
     * @param articleCommentDTO 评论信息
     * @return 评论结果
     */
    @PostMapping("/{articleId}/comments")
    public Result<PostCommentVO> postComment(@PathVariable("articleId") Long articleId, @RequestBody ArticleCommentDTO articleCommentDTO) {
        if (UserContext.getUserContext() == null) {
            return Result.error("请先登录", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            PostCommentVO postCommentVO = articleService.postComment(articleId, articleCommentDTO);
            return Result.success(postCommentVO, "评论成功");
        } catch (RuntimeException e) {
            return Result.error(e.getMessage(), HttpStatus.BAD_REQUEST.value());
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR.value());
        }
    }

    /**
     * 获取文章评论
     * @param articleId 文章ID
     * @return 文章评论
     */
    @GetMapping("/{articleId}/comments")
    public Result<CommentFeedVO> getArticleComments(@PathVariable("articleId") Long articleId,
                                                    @RequestParam(defaultValue = "20") Integer size,
                                                    @RequestParam(required = false) String cursor,
                                                    @RequestParam(required = false) Long rootCommentId) {
        if (UserContext.getUserContext() == null) {
            return Result.error("请先登录", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            CommentFeedVO articleComments = articleService.getArticleComments(articleId, size, cursor, rootCommentId);
            return Result.success(articleComments, "获取文章评论成功");
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage(), HttpStatus.BAD_REQUEST.value());
        } catch (Exception e) {
            log.error("读取评论失败 articleId={}", articleId, e);
            return Result.error("服务器繁忙，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR.value());
        }
    }

    /**
     * 点赞文章
      * @param articleId 文章ID
      * @return 点赞结果
     */
    @PutMapping("/{articleId}/like")
    public Result<ArticleLikeVO> likeArticle(@PathVariable("articleId") Long articleId) {
        if (UserContext.getUserContext() == null) {
            return Result.error("请先登录", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            ArticleLikeVO articleLikeVO = articleService.likeArticle(articleId);
            return Result.success(articleLikeVO, "点赞成功");
        } catch (RuntimeException e) {
            return Result.error(e.getMessage(), HttpStatus.BAD_REQUEST.value());
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR.value());
        }
    }

    /**
     * 取消点赞文章
      * @param articleId 文章ID
      * @return 取消点赞结果
     */
    @DeleteMapping("/{articleId}/like")
    public Result<ArticleLikeVO> unlikeArticle(@PathVariable("articleId") Long articleId) {
        if (UserContext.getUserContext() == null) {
            return Result.error("请先登录", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            ArticleLikeVO articleLikeVO = articleService.unlikeArticle(articleId);
            return Result.success(articleLikeVO, "取消点赞成功");
        } catch (RuntimeException e) {
            return Result.error(e.getMessage(), HttpStatus.BAD_REQUEST.value());
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR.value());
        }
    }

    /**
     * 收藏文章
      * @param articleId 文章ID
      * @return 收藏文章结果
     */
    @PutMapping("/{articleId}/favorite")
    public Result<ArticleFavoriteVO> favoriteArticle(@PathVariable("articleId") Long articleId) {
        if (UserContext.getUserContext() == null) {
            return Result.error("请先登录", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            ArticleFavoriteVO articleFavoriteVO = articleService.favoriteArticle(articleId);
            return Result.success(articleFavoriteVO, "收藏成功");
        } catch (RuntimeException e) {
            return Result.error(e.getMessage(), HttpStatus.BAD_REQUEST.value());
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR.value());
        }
    }

    /**
     * 取消收藏文章
      * @param articleId 文章ID
      * @return 取消收藏文章结果
     */
    @DeleteMapping("/{articleId}/favorite")
    public Result<ArticleFavoriteVO> unfavoriteArticle(@PathVariable("articleId") Long articleId) {
        if (UserContext.getUserContext() == null) {
            return Result.error("请先登录", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            ArticleFavoriteVO articleFavoriteVO = articleService.unfavoriteArticle(articleId);
            return Result.success(articleFavoriteVO, "取消收藏成功");
        } catch (RuntimeException e) {
            return Result.error(e.getMessage(), HttpStatus.BAD_REQUEST.value());
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR.value());
        }
    }

    /**
     * 获取文章点赞信息
     * @param articleId 文章ID
     * @return 文章点赞信息
     */
    @GetMapping("/{articleId}/reactions")
    public Result<ArticleReactionVO> getArticleReactions(@PathVariable("articleId") Long articleId) {
        if (UserContext.getUserContext() == null) {
            return Result.error("请先登录", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            ArticleReactionVO articleReactionVO = articleService.getArticleReactions(articleId);
            return Result.success(articleReactionVO, "获取文章点赞信息成功");
        } catch (RuntimeException e) {
            return Result.error(e.getMessage(), HttpStatus.BAD_REQUEST.value());
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR.value());
        }
    }

    /**
     * 获取文章收藏信息
     * @param userId 用户ID
     * @param size 分页大小
     * @param cursor 分页游标
     * @return 文章收藏信息
     */
    @GetMapping("/{userId}/collections")
    public Result<ArticleFeedVO> getArticleCollections(@PathVariable("userId") Long userId, @RequestParam Integer size, @RequestParam(required = false) String cursor) {
        if (UserContext.getUserContext() == null) {
            return Result.error("请先登录", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            ArticleFeedVO articleFeedVO = articleService.getArticleCollections(userId, size, cursor);
            return Result.success(articleFeedVO, "获取文章收藏信息成功");
        } catch (IOException e) {
            return Result.error("获取文章收藏信息失败，请稍后重试", HttpStatus.SERVICE_UNAVAILABLE.value());
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage(), HttpStatus.BAD_REQUEST.value());
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR.value());
        }
    }

    /**
     * 获取文章点赞信息
     * @param userId 用户ID
     * @param size 分页大小
     * @param cursor 分页游标
     * @return 文章点赞信息
     */
    @GetMapping("/{userId}/liked-articles")
    public Result<ArticleFeedVO> getArticleLikedArticles(@PathVariable("userId") Long userId, @RequestParam Integer size, @RequestParam(required = false) String cursor) {
        if (UserContext.getUserContext() == null) {
            return Result.error("请先登录", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            ArticleFeedVO articleFeedVO = articleService.getArticleLikedArticles(userId, size, cursor);
            return Result.success(articleFeedVO, "获取文章点赞信息成功");
        } catch (IOException e) {
            return Result.error("获取文章点赞信息失败，请稍后重试", HttpStatus.SERVICE_UNAVAILABLE.value());
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage(), HttpStatus.BAD_REQUEST.value());
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR.value());
        }
    }

    /**
     * 删除文章
     * @param articleId 文章ID
     * @return 删除结果
     */
    @DeleteMapping("/{articleId}")
    public Result<Map<String, String>> deleteArticle (@PathVariable Long articleId) {
        if (UserContext.getUserContext() == null) {
            return Result.error("请先登录", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            articleService.deleteArticle(articleId);
            return Result.success(Collections.singletonMap("articleId", articleId.toString()), "删除成功");
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR.value());
        }
    }

    /**
     * 删除评论
     * @param articleId 文章ID
     * @param commentId 评论ID
     * @return 删除结果
     */
    @DeleteMapping("/{articleId}/comments/{commentId}")
    public Result<CommentDeleteVO> deleteComment(@PathVariable Long articleId, @PathVariable Long commentId) {
        if (UserContext.getUserContext() == null) {
            return Result.error("请先登录", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            CommentDeleteVO commentDeleteVO = articleService.deleteComment(articleId, commentId);
            return Result.success(commentDeleteVO, "删除成功");
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage(), HttpStatus.BAD_REQUEST.value());
        } catch (Exception e) {
            return Result.error("服务器繁忙，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR.value());
        }
    }

    @GetMapping("/history")
    public Result<ArticleHistoryFeed> getArticleHistory (@RequestParam Integer size, @RequestParam(required = false) String cursor) {
        if (UserContext.getUserContext() == null) {
            return Result.error("请先登录", HttpStatus.UNAUTHORIZED.value());
        }
        try {
            ArticleHistoryFeed articleHistoryFeed = articleService.getArticleHistory(size, cursor);
            return Result.success(articleHistoryFeed, "获取文章历史成功");
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage(), HttpStatus.BAD_REQUEST.value());
        } catch (Exception e) {
            return Result.error("获取文章历史失败，请稍后重试", HttpStatus.SERVICE_UNAVAILABLE.value());
        }
    }
}
