package com.wjh.knowledge.compilation.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wjh.knowledge.compilation.user.entity.UserStats;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

public interface UserStatsMapper extends BaseMapper<UserStats> {

    @Select("SELECT user_id FROM user_stats WHERE user_id = #{userId} FOR UPDATE")
    Long lockById(@Param("userId") long userId);

    @Update("UPDATE user_stats SET following_count = following_count + #{delta} WHERE user_id = #{userId}")
    void changeFollowingCount(@Param("userId") long userId, @Param("delta") int delta);

    @Update("UPDATE user_stats SET follower_count = follower_count + #{delta}, "
            + "follower_count_version = follower_count_version + 1 WHERE user_id = #{userId}")
    void changeFollowerCount(@Param("userId") long userId, @Param("delta") int delta);
}
