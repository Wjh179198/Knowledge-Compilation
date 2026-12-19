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
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("user_follow_event")
public class UserFollowEvent implements Serializable {
    private static final long serialVersionUID = 1L;
    public static final int PENDING = 0;
    public static final int PROCESSED = 1;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField("follower_id")
    private Long followerId;

    @TableField("followee_id")
    private Long followeeId;

    @TableField("type")
    private Integer type;

    @TableField("status")
    private Integer status;

    @TableField("create_at")
    private LocalDateTime createAt;
}
