package com.wjh.knowledge.compilation.article.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wjh.knowledge.compilation.article.entity.ArticleStats;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

public interface ArticleStatsMapper extends BaseMapper<ArticleStats> {
    @Update("UPDATE article_stats SET view_count = view_count + 1 WHERE article_id = #{id}")
    int incrementViews(@Param("id") long id);

    @Update("UPDATE article_stats SET comment_count = comment_count + 1 WHERE article_id = #{id}")
    int incrementCommentCount(@Param("id") long id);

    @Select("SELECT comment_count FROM article_stats WHERE article_id = #{id}")
    Long selectCommentCount(@Param("id") long id);
}
