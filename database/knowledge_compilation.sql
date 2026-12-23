-- Knowledge Compilation - MySQL 8.0 table definitions
-- Execute in the target database after selecting it with USE <database_name>.
-- MySQL is the source of truth. Redis ZSet stores feed projections; Elasticsearch stores search projections.
-- IDs are unsigned BIGINT and may be used directly as Redis ZSet members / Elasticsearch document IDs.
-- All application timestamps should be written and read in UTC.
-- Article deletion is physical. Child rows are deleted by foreign-key cascades; historical
-- activity events and notifications remain, with snapshots for unavailable targets.
-- Undoing a like, favorite, or follow deletes its current relation row. It does not delete
-- the corresponding activity event or notification.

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

CREATE TABLE article (
    id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '文章主键ID',
    author_id      BIGINT UNSIGNED NOT NULL COMMENT '文章作者用户ID',
    title          VARCHAR(200) NOT NULL COMMENT '文章标题',
    summary        VARCHAR(500) DEFAULT NULL COMMENT '文章摘要，未填写时可从正文生成',
    cover_image_path VARCHAR(512) DEFAULT NULL COMMENT '封面图片路径，无封面时为空',
    published_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '文章发布时间',
    PRIMARY KEY (id),
    KEY idx_article_published (published_at DESC, id DESC),
    KEY idx_article_author_published (author_id, published_at DESC, id DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='文章表，仅保存已发布文章，删除时物理删除';

CREATE TABLE article_content (
    article_id      BIGINT UNSIGNED NOT NULL COMMENT '文章ID',
    body            LONGTEXT NOT NULL COMMENT '纯文本正文，换行统一为LF',
    PRIMARY KEY (article_id),
    CONSTRAINT fk_article_content_article FOREIGN KEY (article_id) REFERENCES article (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='文章正文表';

CREATE TABLE article_body_image (
    article_id  BIGINT UNSIGNED NOT NULL COMMENT '文章ID',
    after_line  INT UNSIGNED NOT NULL COMMENT '按换行符分行，0表示文首，N表示第N行之后',
    sort_order  INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '同一位置的图片按此值升序展示',
    image_path  VARCHAR(512) NOT NULL COMMENT '正文图片路径',
    PRIMARY KEY (article_id, after_line, sort_order),
    CONSTRAINT ck_body_image_path CHECK (CHAR_LENGTH(TRIM(image_path)) > 0),
    CONSTRAINT fk_body_image_article FOREIGN KEY (article_id) REFERENCES article (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='文章正文图片表，每次插图一条记录';

CREATE TABLE article_stats (
    article_id       BIGINT UNSIGNED NOT NULL COMMENT '文章ID',
    view_count       BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '浏览次数，每次成功打开文章加一',
    like_count       BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '当前文章点赞数',
    favorite_count   BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '当前文章收藏数',
    comment_count    BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '文章评论和回复总数',
    updated_at       DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '统计更新时间',
    PRIMARY KEY (article_id),
    CONSTRAINT fk_article_stats_article FOREIGN KEY (article_id) REFERENCES article (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='文章统计表';

CREATE TABLE user_follow (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '关注关系主键ID',
    follower_id  BIGINT UNSIGNED NOT NULL COMMENT '发起关注的用户ID',
    followee_id  BIGINT UNSIGNED NOT NULL COMMENT '被关注的用户ID',
    created_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '关注时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_follow_pair (follower_id, followee_id),
    KEY idx_user_follow_followee (followee_id, follower_id),
    CONSTRAINT ck_user_follow_not_self CHECK (follower_id <> followee_id),
    CONSTRAINT fk_user_follow_follower FOREIGN KEY (follower_id) REFERENCES user_account (id) ON DELETE CASCADE,
    CONSTRAINT fk_user_follow_followee FOREIGN KEY (followee_id) REFERENCES user_account (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='当前用户关注关系表';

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

CREATE TABLE article_like (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '文章点赞关系主键ID',
    article_id  BIGINT UNSIGNED NOT NULL COMMENT '被点赞的文章ID',
    user_id     BIGINT UNSIGNED NOT NULL COMMENT '点赞用户ID',
    created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '点赞时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_article_like_user_article (user_id, article_id),
    KEY idx_article_like_user_time (user_id, created_at DESC, id DESC),
    KEY idx_article_like_article (article_id),
    CONSTRAINT fk_article_like_article FOREIGN KEY (article_id) REFERENCES article (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='当前文章点赞关系表';

CREATE TABLE article_favorite (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '文章收藏关系主键ID',
    article_id  BIGINT UNSIGNED NOT NULL COMMENT '被收藏的文章ID',
    user_id     BIGINT UNSIGNED NOT NULL COMMENT '收藏用户ID',
    created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '收藏时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_article_favorite_user_article (user_id, article_id),
    KEY idx_article_favorite_user_time (user_id, created_at DESC, id DESC),
    KEY idx_article_favorite_article (article_id),
    CONSTRAINT fk_article_favorite_article FOREIGN KEY (article_id) REFERENCES article (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='当前文章收藏关系表，仅收藏者本人可查看列表';

CREATE TABLE article_comment (
    id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '评论主键ID',
    article_id         BIGINT UNSIGNED NOT NULL COMMENT '所属文章ID',
    author_id          BIGINT UNSIGNED NOT NULL COMMENT '评论发布者用户ID',
    parent_comment_id  BIGINT UNSIGNED DEFAULT NULL COMMENT '直接回复的评论ID，顶层评论为空',
    root_comment_id    BIGINT UNSIGNED DEFAULT NULL COMMENT '所属顶层评论ID，顶层评论为空',
    reply_to_user_id   BIGINT UNSIGNED DEFAULT NULL COMMENT '被回复的用户ID，顶层评论为空',
    content            TEXT NOT NULL COMMENT '评论或回复内容',
    like_count         BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '当前评论点赞数',
    created_at         DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '评论发布时间',
    PRIMARY KEY (id),
    KEY idx_article_comment_thread (article_id, root_comment_id, created_at, id),
    KEY idx_article_comment_parent (parent_comment_id, created_at, id),
    KEY idx_article_comment_author (author_id, created_at DESC, id DESC),
    CONSTRAINT ck_article_comment_reply_fields CHECK (
        (parent_comment_id IS NULL AND root_comment_id IS NULL AND reply_to_user_id IS NULL)
        OR (parent_comment_id IS NOT NULL AND root_comment_id IS NOT NULL AND reply_to_user_id IS NOT NULL)
    ),
    CONSTRAINT fk_article_comment_article FOREIGN KEY (article_id) REFERENCES article (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='文章评论及回复表';

CREATE TABLE comment_like (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '评论点赞关系主键ID',
    comment_id  BIGINT UNSIGNED NOT NULL COMMENT '被点赞的评论ID',
    user_id     BIGINT UNSIGNED NOT NULL COMMENT '点赞用户ID',
    created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '点赞时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_comment_like_user_comment (user_id, comment_id),
    KEY idx_comment_like_comment (comment_id),
    CONSTRAINT fk_comment_like_comment FOREIGN KEY (comment_id) REFERENCES article_comment (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='当前评论点赞关系表';

CREATE TABLE activity_event (
    id                       BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '用户动态事件主键ID',
    actor_user_id            BIGINT UNSIGNED NOT NULL COMMENT '执行行为的用户ID',
    action_type              TINYINT UNSIGNED NOT NULL COMMENT '行为类型：1发文，2文章点赞，3收藏，4评论，5回复，6评论点赞，7关注',
    target_type              TINYINT UNSIGNED NOT NULL COMMENT '目标类型：1文章，2评论，3用户',
    target_id                BIGINT UNSIGNED NOT NULL COMMENT '行为目标ID，保留历史记录故不设外键',
    article_id               BIGINT UNSIGNED DEFAULT NULL COMMENT '关联文章ID，保留历史记录故不设外键',
    visibility               TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '动态可见范围：0仅本人，1公开；收藏固定为0',
    target_title_snapshot    VARCHAR(200) DEFAULT NULL COMMENT '行为发生时的文章标题快照',
    content_excerpt_snapshot VARCHAR(500) DEFAULT NULL COMMENT '行为发生时的评论内容摘要快照',
    created_at               DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '行为发生时间',
    PRIMARY KEY (id),
    KEY idx_activity_actor_time (actor_user_id, created_at DESC, id DESC),
    KEY idx_activity_actor_visibility_time (actor_user_id, visibility, created_at DESC, id DESC),
    KEY idx_activity_article (article_id, created_at DESC, id DESC),
    CONSTRAINT ck_activity_visibility CHECK (visibility IN (0, 1)),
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

CREATE TABLE outbox_event (
    id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '异步事件主键ID',
    event_type     VARCHAR(64) NOT NULL COMMENT '事件类型，如文章发布、文章删除、用户打V状态变更',
    aggregate_type VARCHAR(32) NOT NULL COMMENT '业务对象类型，如文章或用户',
    aggregate_id   BIGINT UNSIGNED NOT NULL COMMENT '业务对象ID，对象可被物理删除故不设外键',
    payload_json   JSON NOT NULL COMMENT '事件载荷JSON',
    status         TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '处理状态：0待处理，1已完成，2待重试，3处理失败',
    retry_count    INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '已重试次数',
    next_retry_at  DATETIME(3) DEFAULT NULL COMMENT '下次重试时间',
    created_at     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '事件创建时间',
    processed_at   DATETIME(3) DEFAULT NULL COMMENT '事件处理完成时间',
    PRIMARY KEY (id),
    KEY idx_outbox_status_retry (status, next_retry_at, id),
    KEY idx_outbox_aggregate (aggregate_type, aggregate_id, id),
    CONSTRAINT ck_outbox_status CHECK (status IN (0, 1, 2, 3))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='异步事件表，用于可靠同步Redis、ES和通知';

-- Feed projection rules (Redis, not additional MySQL tables):
-- 1. Every published article goes into the global article ZSet and its author's article ZSet.
-- 2. If author.is_verified = 0, also ZADD to every current follower's inbox ZSet.
-- 3. If author.is_verified = 1, skip fan-out for all followers. When reading a follower's feed, merge the
--    inbox ZSet with followed V authors' article ZSets, then deduplicate by article ID.
-- 4. Backfill all articles of newly followed normal authors in batches. On every inbox write,
--    keep only the newest 1000 articles by publication time across all authors.
--    On unfollow, remove all articles of that author, including verified authors.
-- 5. Favorites are stored in a private per-user ZSet and must never be exposed through a public feed.
-- 6. On article deletion, remove it from Redis and Elasticsearch. A reader must still verify
--    returned IDs against MySQL, because asynchronous projection cleanup may lag.
-- 7. Changes to is_verified require rebuilding or invalidating affected feed projections.
-- 8. Sort each feed by publication/action time plus ID as a deterministic tie-breaker.
--
-- Suggested Elasticsearch hot score for published articles, refreshed after counter changes
-- and periodically to account for age:
-- (view_count + 5 * like_count + 8 * favorite_count + 10 * comment_count)
-- / POWER(hours_since_publication + 2, 1.2)
-- Time search uses published_at DESC, id DESC; hot search uses hot_score DESC, id DESC.
