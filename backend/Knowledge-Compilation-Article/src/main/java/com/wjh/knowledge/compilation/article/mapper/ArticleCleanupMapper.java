package com.wjh.knowledge.compilation.article.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

public interface ArticleCleanupMapper {
    @Insert("INSERT INTO article_delete_task (article_id) VALUES (#{id})")
    void enqueue(@Param("id") long id);

    @Select("SELECT article_id FROM article_delete_task WHERE next_run_at <= NOW(3) " +
            "ORDER BY next_run_at, article_id LIMIT 1 FOR UPDATE SKIP LOCKED")
    Long lockNext();

    @Delete("DELETE FROM article_like WHERE article_id = #{id} ORDER BY id LIMIT #{size}")
    int deleteLikes(@Param("id") long id, @Param("size") int size);

    @Delete("DELETE FROM article_favorite WHERE article_id = #{id} ORDER BY id LIMIT #{size}")
    int deleteFavorites(@Param("id") long id, @Param("size") int size);

    @Delete("DELETE FROM article_comment WHERE article_id = #{id} ORDER BY id LIMIT #{size}")
    int deleteComments(@Param("id") long id, @Param("size") int size);

    @Delete("DELETE FROM article_delete_task WHERE article_id = #{id}")
    void finish(@Param("id") long id);

    @Update("UPDATE article_delete_task SET next_run_at = NOW(3), retry_count = 0 WHERE article_id = #{id}")
    void requeue(@Param("id") long id);

    @Update("UPDATE article_delete_task SET next_run_at = TIMESTAMPADD(SECOND, " +
            "LEAST(300, POW(2, LEAST(retry_count, 9))), NOW(3)), retry_count = retry_count + 1 " +
            "WHERE article_id = #{id}")
    void retryLater(@Param("id") long id);
}
