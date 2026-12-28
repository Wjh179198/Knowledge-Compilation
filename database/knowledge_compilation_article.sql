-- MySQL 8.0.16+ · 知集文章库
SET NAMES utf8mb4;
CREATE DATABASE IF NOT EXISTS knowledge_compilation_article
    CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE knowledge_compilation_article;
-- 作者和互动用户通过用户 ID 关联，不建立跨库外键。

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

CREATE TABLE article_comment (
    id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '评论主键ID',
    article_id         BIGINT UNSIGNED NOT NULL COMMENT '所属文章ID',
    author_id          BIGINT UNSIGNED NOT NULL COMMENT '评论发布者用户ID',
    author_nickname    VARCHAR(64) NOT NULL COMMENT '评论者昵称快照',
    author_avatarUrl   VARCHAR(512) DEFAULT NULL COMMENT '评论者头像快照',
    parent_comment_id  BIGINT UNSIGNED DEFAULT NULL COMMENT '直接回复的评论ID，顶层评论为空',
    root_comment_id    BIGINT UNSIGNED DEFAULT NULL COMMENT '所属顶层评论ID，顶层评论为空',
    reply_to_user_id   BIGINT UNSIGNED DEFAULT NULL COMMENT '被回复的用户ID，顶层评论为空',
    reply_to_user_nickname VARCHAR(64) DEFAULT NULL COMMENT '被回复用户昵称快照',
    content            TEXT NOT NULL COMMENT '评论或回复内容',
    like_count         BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '当前评论点赞数',
    reply_count        BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '根评论下的回复总数',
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

CREATE TABLE article_like (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '文章点赞关系主键ID',
    article_id  BIGINT UNSIGNED NOT NULL COMMENT '被点赞的文章ID',
    user_id     BIGINT UNSIGNED NOT NULL COMMENT '点赞用户ID',
    created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '点赞时间',
    PRIMARY KEY (id),
    KEY idx_article_like_user_id_id (user_id, id DESC),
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
    KEY idx_article_favorite_user_id_id (user_id, id DESC),
    UNIQUE KEY uk_article_favorite_user_article (user_id, article_id),
    KEY idx_article_favorite_user_time (user_id, created_at DESC, id DESC),
    KEY idx_article_favorite_article (article_id),
    CONSTRAINT fk_article_favorite_article FOREIGN KEY (article_id) REFERENCES article (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='当前文章收藏关系表，仅收藏者本人可查看列表';
