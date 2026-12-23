package com.wjh.knowledge.compilation.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wjh.knowledge.compilation.user.entity.UserFollow;
import com.wjh.knowledge.compilation.user.dto.ArticleAudiencePage;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface UserFollowMapper extends BaseMapper<UserFollow> {

    @Select("SELECT follower_id AS id FROM user_follow " +
            "WHERE followee_id = #{authorId} AND follower_id > #{cursor} " +
            "ORDER BY follower_id LIMIT #{size}")
    List<ArticleAudiencePage.Follower> articleAudience(@Param("authorId") long authorId,
                                                      @Param("cursor") long cursor, @Param("size") int size);
}
