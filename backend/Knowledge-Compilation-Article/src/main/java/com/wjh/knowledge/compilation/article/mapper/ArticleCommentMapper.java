package com.wjh.knowledge.compilation.article.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wjh.knowledge.compilation.article.entity.ArticleComment;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

public interface ArticleCommentMapper extends BaseMapper<ArticleComment> {
    @Update("UPDATE article_comment SET reply_count = reply_count + 1 " +
            "WHERE id = #{rootId} AND article_id = #{articleId} AND root_comment_id IS NULL")
    int incrementReplyCount(@Param("articleId") long articleId, @Param("rootId") long rootId);

    @Update("UPDATE article_comment SET reply_count = reply_count - 1 WHERE id = #{commentId} AND reply_count > 0")
    void decrementReplyCount(Long commentId);
}
