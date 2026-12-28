-- 在仓库根目录启动 MySQL 命令行客户端，执行 SOURCE database/knowledge_compilation.sql
-- 两个服务也可以各自直接执行对应的独立建库脚本。
SOURCE database/knowledge_compilation_user.sql;
SOURCE database/knowledge_compilation_article.sql;
