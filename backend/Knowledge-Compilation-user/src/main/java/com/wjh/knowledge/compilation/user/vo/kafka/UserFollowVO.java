package com.wjh.knowledge.compilation.user.vo.kafka;

import lombok.Builder;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

@Data
@Builder
public class UserFollowVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private String followerId;

    private String followeeId;
    private Long followerCount;
    private Long followerCountVersion;

    private String type; // 0 表示取消关注，1 表示关注

    private LocalDateTime followTime; // 关注时间
}
