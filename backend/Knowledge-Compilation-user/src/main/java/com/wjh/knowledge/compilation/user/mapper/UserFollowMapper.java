package com.wjh.knowledge.compilation.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wjh.knowledge.compilation.user.entity.UserFollow;
import com.wjh.knowledge.compilation.user.dto.ArticleAudiencePage;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface UserFollowMapper extends BaseMapper<UserFollow> {

    @Select("SELECT f.follower_id AS id, (r.id IS NOT NULL) AS mutual " +
            "FROM user_follow f LEFT JOIN user_follow r " +
            "ON r.follower_id = f.followee_id AND r.followee_id = f.follower_id " +
            "WHERE f.followee_id = #{authorId} AND f.follower_id > #{cursor} " +
            "ORDER BY f.follower_id LIMIT #{size}")
    List<ArticleAudiencePage.Follower> articleAudience(@Param("authorId") long authorId,
                                                      @Param("cursor") long cursor, @Param("size") int size);
}
