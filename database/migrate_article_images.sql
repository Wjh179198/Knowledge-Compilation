-- MySQL 8.0，适用于尚未增加图片表的原始库，暂停文章写入后执行一次。
-- 新库直接使用 knowledge_compilation.sql。旧正文原样保留，原有标记将按普通文字显示。
ALTER TABLE article
    ADD COLUMN cover_image_path VARCHAR(512) DEFAULT NULL COMMENT '封面图片路径，无封面时为空' AFTER summary;

ALTER TABLE article_content
    DROP CHECK ck_article_content_format,
    DROP COLUMN content_format,
    MODIFY COLUMN body LONGTEXT NOT NULL COMMENT '纯文本正文，换行统一为LF';

CREATE TABLE article_body_image (
    article_id  BIGINT UNSIGNED NOT NULL COMMENT '文章ID',
    after_line  INT UNSIGNED NOT NULL COMMENT '按换行符分行，0表示文首，N表示第N行之后',
    sort_order  INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '同一位置的图片按此值升序展示',
    image_path  VARCHAR(512) NOT NULL COMMENT '正文图片路径',
    PRIMARY KEY (article_id, after_line, sort_order),
    CONSTRAINT ck_body_image_path CHECK (CHAR_LENGTH(TRIM(image_path)) > 0),
    CONSTRAINT fk_body_image_article FOREIGN KEY (article_id) REFERENCES article (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='文章正文图片表，每次插图一条记录';
