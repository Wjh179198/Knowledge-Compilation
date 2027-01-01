package com.wjh.knowledge.compilation.chat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wjh.knowledge.compilation.chat.dto.ConversationRow;
import com.wjh.knowledge.compilation.chat.entity.ChatConversation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface ChatConversationMapper extends BaseMapper<ChatConversation> {
    // 置顶状态属于当前用户，最后一条消息属于双方共用的会话。
    @Select("SELECT c.id AS conversation_id, c.last_message_id, COALESCE(uc.is_top, 0) AS is_top, " +
            "COALESCE(uc.unread_count, 0) AS unread_count, " +
            "CASE WHEN c.user_min_id = #{user} THEN c.user_max_id ELSE c.user_min_id END AS peer_id " +
            "FROM chat_user_conversation uc JOIN chat_conversation c ON c.id = uc.conversation_id " +
            "WHERE uc.user_id = #{user} AND #{user} IN (c.user_min_id, c.user_max_id) " +
            "AND COALESCE(uc.is_top, 0) = #{top} AND c.last_message_id IS NOT NULL " +
            "AND (#{before,jdbcType=BIGINT} IS NULL OR c.last_message_id < #{before,jdbcType=BIGINT}) " +
            "ORDER BY c.last_message_id DESC LIMIT #{limit}")
    List<ConversationRow> recent(@Param("user") long user, @Param("top") int top,
                                 @Param("before") Long before, @Param("limit") int limit);

    default ChatConversation findPair(long low, long high, boolean lock) {
        return selectOne(Wrappers.<ChatConversation>lambdaQuery()
                .eq(ChatConversation::getUserMinId, low)
                .eq(ChatConversation::getUserMaxId, high)
                .last(lock, "FOR UPDATE"));
    }
}
