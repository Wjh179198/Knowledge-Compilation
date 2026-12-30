package com.wjh.knowledge.compilation.user.vo.kafka;

import lombok.Builder;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NotificationMessage {

    // 动态事件ID
    private Long eventId;

    // 通知接收者ID
    private Long receiverUserId;

    // 提及的用户ID列表
    private List<String> mentions;

    // 通知类型
    private Integer notificationType;

    // 发生时间
    private LocalDateTime createdAt;
}
