package com.wjh.knowledge.compilation.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wjh.knowledge.compilation.user.entity.ActivityEvent;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

public interface ActivityEventMapper extends BaseMapper<ActivityEvent> {

    @Update("UPDATE activity_event SET is_deleted = 1 WHERE actor_user_id = #{actorUserId} " +
            "AND action_type = #{actionType} AND target_type = #{targetType} " +
            "AND target_id = #{targetId} AND is_deleted = 0")
    int markDeleted(@Param("actorUserId") long actorUserId, @Param("actionType") int actionType,
                    @Param("targetType") int targetType, @Param("targetId") long targetId);
}
