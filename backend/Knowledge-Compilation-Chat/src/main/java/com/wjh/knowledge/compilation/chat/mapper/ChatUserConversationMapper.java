package com.wjh.knowledge.compilation.chat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wjh.knowledge.compilation.chat.entity.ChatUserConversation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ChatUserConversationMapper extends BaseMapper<ChatUserConversation> {
    @Select("SELECT COALESCE(SUM(unread_count), 0) FROM chat_user_conversation WHERE user_id = #{userId}")
    long totalUnread(@Param("userId") long userId);
}
