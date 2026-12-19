-- 暂停关注和取关，先用旧服务处理完旧消息及待补发记录，再切换服务。
-- 保留旧列和历史记录，不将已有关系重复投递到 ES。
CREATE TABLE IF NOT EXISTS user_follow_event (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '关注事件ID',
    follower_id BIGINT UNSIGNED NOT NULL COMMENT '操作用户ID',
    followee_id BIGINT UNSIGNED NOT NULL COMMENT '目标用户ID',
    type        TINYINT UNSIGNED NOT NULL COMMENT '0取关 1关注',
    status      TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '0待处理 1已处理',
    create_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '事件创建时间',
    PRIMARY KEY (id),
    KEY idx_follow_event_status_id (status, id),
    CONSTRAINT ck_follow_event_type CHECK (type IN (0, 1)),
    CONSTRAINT ck_follow_event_status CHECK (status IN (0, 1)),
    CONSTRAINT ck_follow_event_not_self CHECK (follower_id <> followee_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='关注与取关事件表';
