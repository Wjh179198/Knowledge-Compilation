package com.wjh.knowledge.compilation.user.vo.kafka;

import lombok.Builder;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NotificationMessage {

    // 动态事件ID
    private Long eventId;

    // 通知接收者ID
    private Long receiverUserId;

    // 通知类型
    private Integer notificationType;

    // 发生时间
    private LocalDateTime createdAt;
}
