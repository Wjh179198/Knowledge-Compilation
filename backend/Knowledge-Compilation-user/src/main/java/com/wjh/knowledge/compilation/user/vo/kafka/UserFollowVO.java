package com.wjh.knowledge.compilation.user.vo.kafka;

import lombok.Builder;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserFollowVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long eventId;

    private String followerId;

    private String followeeId;

    private String type; // 0 表示取消关注，1 表示关注

    private LocalDateTime followTime; // 关注时间
}
