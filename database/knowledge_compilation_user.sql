-- MySQL 8.0.16+ · 知集用户库
SET NAMES utf8mb4;
CREATE DATABASE IF NOT EXISTS knowledge_compilation_user
    CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE knowledge_compilation_user;
-- 取消关注、点赞或收藏时软删除动态，保留历史通知的事件引用。

CREATE TABLE user_account (
    id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '用户主键ID',
    phone              VARCHAR(20) NOT NULL COMMENT '注册和登录使用的手机号',
    password_hash      VARCHAR(255) NOT NULL COMMENT '密码哈希值，不存储明文密码',
    nickname           VARCHAR(64) NOT NULL COMMENT '用户昵称',
    avatar_url         VARCHAR(512) DEFAULT NULL COMMENT '头像地址',
    bio                VARCHAR(500) DEFAULT NULL COMMENT '个人简介',
    is_verified        TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否打V：0普通用户主动推送，1打V用户读取时合并',
    account_status     TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '账号状态：1正常，2禁用',
    created_at         DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '账号创建时间',
    updated_at         DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '账号更新时间',
    last_login_at      DATETIME(3) DEFAULT NULL COMMENT '最近登录时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_account_phone (phone),
    CONSTRAINT ck_user_account_verified CHECK (is_verified IN (0, 1)),
    CONSTRAINT ck_user_account_status CHECK (account_status IN (1, 2))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户账号表';

CREATE TABLE user_stats (
    user_id                       BIGINT UNSIGNED NOT NULL COMMENT '用户ID',
    article_count                 BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '已发表文章数',
    following_count               BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '关注人数',
    follower_count                BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '粉丝人数',
    article_likes_received_count  BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '发表文章获得的点赞总数',
    updated_at                    DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '统计更新时间',
    PRIMARY KEY (user_id),
    CONSTRAINT fk_user_stats_user FOREIGN KEY (user_id) REFERENCES user_account (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户统计表';

CREATE TABLE user_follow (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '关注关系主键ID',
    follower_id  BIGINT UNSIGNED NOT NULL COMMENT '发起关注的用户ID',
    followee_id  BIGINT UNSIGNED NOT NULL COMMENT '被关注的用户ID',
    created_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '关注时间',
    PRIMARY KEY (id),
    KEY idx_user_follow_followee_id_id (followee_id, id DESC),
    KEY idx_user_follow_follower_id_id (follower_id, id DESC),
    UNIQUE KEY uk_user_follow_pair (follower_id, followee_id),
    KEY idx_user_follow_followee (followee_id, follower_id),
    CONSTRAINT ck_user_follow_not_self CHECK (follower_id <> followee_id),
    CONSTRAINT fk_user_follow_follower FOREIGN KEY (follower_id) REFERENCES user_account (id) ON DELETE CASCADE,
    CONSTRAINT fk_user_follow_followee FOREIGN KEY (followee_id) REFERENCES user_account (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='当前用户关注关系表';

CREATE TABLE user_follow_event (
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

CREATE TABLE activity_event (
    id                       BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '用户动态事件主键ID',
    actor_user_id            BIGINT UNSIGNED NOT NULL COMMENT '执行行为的用户ID',
    action_type              TINYINT UNSIGNED NOT NULL COMMENT '行为类型：1发文，2文章点赞，3收藏，4评论，5回复，6评论点赞，7关注',
    target_type              TINYINT UNSIGNED NOT NULL COMMENT '目标类型：1文章，2评论，3用户',
    target_id                BIGINT UNSIGNED NOT NULL COMMENT '行为目标ID，保留历史记录故不设外键',
    article_id               BIGINT UNSIGNED DEFAULT NULL COMMENT '关联文章ID，保留历史记录故不设外键',
    visibility               TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '动态可见范围：0仅本人，1公开；收藏固定为0',
    is_deleted               TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '是否删除：0未删除，1已删除',
    target_title_snapshot    VARCHAR(200) DEFAULT NULL COMMENT '行为发生时的文章标题快照',
    content_excerpt_snapshot VARCHAR(500) DEFAULT NULL COMMENT '行为发生时的评论内容摘要快照',
    created_at               DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '行为发生时间',
    PRIMARY KEY (id),
    KEY idx_activity_actor_time (actor_user_id, created_at DESC, id DESC),
    KEY idx_activity_actor_visibility_time (actor_user_id, visibility, created_at DESC, id DESC),
    KEY idx_activity_actor_deleted_id (actor_user_id, is_deleted, id DESC),
    KEY idx_activity_action_target (actor_user_id, action_type, target_type, target_id, is_deleted),
    KEY idx_activity_article (article_id, created_at DESC, id DESC),
    CONSTRAINT ck_activity_visibility CHECK (visibility IN (0, 1)),
    CONSTRAINT ck_activity_deleted CHECK (is_deleted IN (0, 1)),
    CONSTRAINT ck_activity_action CHECK (action_type BETWEEN 1 AND 7),
    CONSTRAINT ck_activity_target CHECK (target_type BETWEEN 1 AND 3),
    CONSTRAINT fk_activity_actor FOREIGN KEY (actor_user_id) REFERENCES user_account (id) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户动态历史事件表';

CREATE TABLE notification (
    id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '通知主键ID',
    receiver_user_id  BIGINT UNSIGNED NOT NULL COMMENT '通知接收者用户ID',
    event_id          BIGINT UNSIGNED NOT NULL COMMENT '关联的用户动态事件ID',
    notification_type TINYINT UNSIGNED NOT NULL COMMENT '通知类型：1被关注，2评论被回复，3评论被点赞，4文章被点赞，5文章被收藏，6文章被评论',
    read_at           DATETIME(3) DEFAULT NULL COMMENT '通知阅读时间，为空表示未读并显示红点',
    created_at        DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '通知创建时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_notification_receiver_event_type (receiver_user_id, event_id, notification_type),
    KEY idx_notification_unread (receiver_user_id, read_at, created_at DESC, id DESC),
    KEY idx_notification_time (receiver_user_id, created_at DESC, id DESC),
    CONSTRAINT ck_notification_type CHECK (notification_type BETWEEN 1 AND 6),
    CONSTRAINT fk_notification_receiver FOREIGN KEY (receiver_user_id) REFERENCES user_account (id) ON DELETE CASCADE,
    CONSTRAINT fk_notification_event FOREIGN KEY (event_id) REFERENCES activity_event (id) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户通知表，同一事件的不同通知类型不合并';
