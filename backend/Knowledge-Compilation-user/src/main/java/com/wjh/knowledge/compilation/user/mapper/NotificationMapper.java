package com.wjh.knowledge.compilation.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wjh.knowledge.compilation.user.entity.Notification;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

public interface NotificationMapper extends BaseMapper<Notification> {

    @Update("UPDATE notification SET read_at = #{now} WHERE receiver_user_id = #{userId} " +
            "AND id = #{id} AND read_at IS NULL")
    int markRead(@Param("userId") long userId, @Param("id") long id, @Param("now") LocalDateTime now);

    @Select("SELECT COUNT(*) FROM notification WHERE receiver_user_id = #{userId} AND id = #{id}")
    int countOwned(@Param("userId") long userId, @Param("id") long id);

    @Update("UPDATE notification SET read_at = #{now} WHERE receiver_user_id = #{userId} AND read_at IS NULL")
    int batchUpdateReadAt(@Param("now") LocalDateTime now, @Param("userId") long userId);

    @Select("SELECT COUNT(*) FROM notification WHERE receiver_user_id = #{userId} AND read_at IS NULL")
    long countUnread(@Param("userId") long userId);

    @Select("SELECT id FROM notification WHERE receiver_user_id = #{userId} AND read_at IS NULL LIMIT #{limit}")
    List<Long> unreadIds(@Param("userId") long userId, @Param("limit") int limit);

    void batchInsert(@Param("notifications") List<Notification> notifications);

}
