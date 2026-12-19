package com.wjh.knowledge.compilation.user.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

@Data
@TableName("user_stats")
public class UserStats implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "user_id", type = IdType.INPUT)
    private Long userId;

    @TableField("article_count")
    private Long articleCount;

    @TableField("following_count")
    private Long followingCount;

    @TableField("follower_count")
    private Long followerCount;

    @TableField("follower_count_version")
    private Long followerCountVersion;

    @TableField("article_likes_received_count")
    private Long articleLikesReceivedCount;

    @TableField("updated_at")
    private LocalDateTime updatedAt;
}
