package com.wjh.knowledge.compilation.article.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wjh.knowledge.compilation.article.entity.Article;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

public interface ArticleMapper extends BaseMapper<Article> {
    // 同一篇文章的并发消费串行执行，事务提交后重投才能看到 status=1。
    @Select("SELECT id, author_id AS authorId, status FROM article WHERE id = #{id} FOR UPDATE")
    Article lockPublication(@Param("id") long id);

    @Update("UPDATE article SET status = 1 WHERE id = #{id} AND status = 0")
    int markProcessed(@Param("id") long id);
}
