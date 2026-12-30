package com.wjh.knowledge.compilation.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wjh.knowledge.compilation.user.entity.UserStats;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

public interface UserStatsMapper extends BaseMapper<UserStats> {

    @Select("SELECT article_count FROM user_stats WHERE user_id = #{authorId}")
    Long getArticleCount(@Param("authorId") long authorId);

    @Update("UPDATE user_stats SET article_count = article_count + 1 WHERE user_id = #{authorId}")
    int incrementArticleCount(@Param("authorId") long authorId);

    @Update("UPDATE user_stats SET following_count = following_count + #{delta} WHERE user_id = #{userId}")
    int changeFollowingCount(@Param("userId") long userId, @Param("delta") int delta);

    @Update("UPDATE user_stats SET follower_count = follower_count + #{delta} WHERE user_id = #{userId}")
    int changeFollowerCount(@Param("userId") long userId, @Param("delta") int delta);

    @Update("UPDATE user_stats SET article_count = article_count - 1 WHERE user_id = #{authorId}")
    int decrementArticleCount(long authorId);
}
