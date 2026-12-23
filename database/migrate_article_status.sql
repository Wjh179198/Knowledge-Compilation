-- MySQL 8.0，选择业务库并停用依赖 article.status 的旧版 Article 服务后执行。
SET @has_status = EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'article' AND column_name = 'status'
);
SET @has_check = EXISTS (
    SELECT 1 FROM information_schema.table_constraints
    WHERE table_schema = DATABASE() AND table_name = 'article'
      AND constraint_type = 'CHECK' AND constraint_name = 'ck_article_status'
);
SET @ddl = IF(@has_status, CONCAT('ALTER TABLE article ',
    IF(@has_check, 'DROP CHECK ck_article_status, ', ''), 'DROP COLUMN status'), 'SELECT 1');
PREPARE drop_article_status FROM @ddl;
EXECUTE drop_article_status;
DEALLOCATE PREPARE drop_article_status;
