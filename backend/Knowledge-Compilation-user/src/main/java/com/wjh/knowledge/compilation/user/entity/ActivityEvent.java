package com.wjh.knowledge.compilation.user.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.LocalDateTime;

@Data
@TableName("activity_event")
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ActivityEvent implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField("actor_user_id")
    private Long actorUserId;

    @TableField("action_type")
    private Integer actionType;

    @TableField("target_type")
    private Integer targetType;

    @TableField("target_id")
    private Long targetId;

    @TableField("article_id")
    private Long articleId;

    private Integer visibility;

    @Builder.Default
    @TableField("is_deleted")
    private Integer isDeleted = 0;

    @TableField("target_title_snapshot")
    private String targetTitleSnapshot;

    @TableField("content_excerpt_snapshot")
    private String contentExcerptSnapshot;

    @TableField("created_at")
    private LocalDateTime createdAt;
}
