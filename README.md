# 知集 · Knowledge Compilation

知集是一个基于 Vue 3 和 Spring Cloud 的知识分享社区。游客可以浏览首页和文章正文。登录后可以发布图文、搜索文章和用户、关注作者，并通过评论、点赞和收藏参与互动。

[本地启动](#本地启动) · [接口文档](#接口文档) · [验证与测试](#验证与测试) · [常见问题](#常见问题)

## 功能概览

| 模块 | 主要功能 |
| --- | --- |
| 账号与主页 | 短信注册、密码或验证码登录、编辑资料、修改密码、查看关注与粉丝列表 |
| 文章 | 纯文本编辑、插入图片、封面与摘要、发布前预览、文章详情 |
| 搜索与推荐 | 首页按互动分排序，搜索默认查文章，可切换到用户，支持关键词高亮 |
| 关注流 | 合并普通作者和大 V 的文章，按发布时间和文章 ID 使用游标翻页 |
| 社区互动 | 根评论与按需展开的回复、文章点赞和收藏、取消操作、个人动态 |
| 消息中心 | 未读角标、单条和全部已读、SSE 实时通知、多标签页已读同步 |

收藏列表和收藏动态仅本人可见。作者收到匿名收藏通知。取消关注、点赞或收藏后，对应动态从主页隐藏，历史通知保留。

## 项目结构

```text
Knowledge-Compilation/
├── backend/
│   ├── pom.xml                       Maven 聚合工程
│   ├── Knowledge-Compilation-GateWay/  请求路由、登录校验、会话续期
│   ├── Knowledge-Compilation-user/     账号、关系、动态、通知、图片上传
│   └── Knowledge-Compilation-Article/  文章、评论、互动、搜索与关注流
├── frontend/                         Vue 单页应用与前端测试
├── database/                         MySQL 建表、迁移、回填及 ES 索引脚本
└── docs/                             接口约定与请求示例
```

## 服务架构

```mermaid
flowchart LR
    Web[Vue 前端] --> GW[Gateway]
    GW --> User[User 服务]
    GW --> Article[Article 服务]
    GW --> Redis[(Redis)]
    User <-->|OpenFeign| Article
    User & Article --> MySQL[(MySQL)]
    User & Article --> Redis
    User & Article <--> Kafka
    User & Article --> ES[(Elasticsearch)]
    User --> OSS[阿里云 OSS]
    User --> SMS[短信服务]
```

三个后端服务通过 Nacos 注册与发现。前端统一访问网关，服务之间通过 OpenFeign 调用内部接口。

- **文章发布**。MySQL 保存正文、图片和统计。事务提交后发送 Kafka 消息，消费者更新 ES 和关注流。搜索结果可能比文章详情稍晚出现。
- **关注流**。普通作者发文时推送到粉丝的 Redis ZSet，每个收件箱保留最新 1000 篇。大 V 的文章写入作者自己的 ZSet。读取时并行查询两类数据，合并去重后从 ES 批量读取文章卡片。
- **互动计数**。点赞、收藏和评论消息触发消费者重新查询 MySQL 计数，再更新 ES，避免重复消费时重复累加。
- **实时通知**。通知持久化到 MySQL，Redis 缓存未读集合。User 服务通过 SSE 推送变化，浏览器重连后重新读取未读数。当前连接保存在单个 User 实例的内存中。

## 本地启动

以下步骤适用于单机开发环境。除特别说明外，命令从仓库根目录执行。

### 1. 准备环境

| 依赖 | 版本或用途 |
| --- | --- |
| JDK、Maven | Java 8，建议 Maven 3.9.x，IDE 需启用 Lombok 注解处理 |
| Node.js、npm | 建议 Node.js 22 或 24，前端使用 Vue 3、Vite 6 |
| MySQL | 8.0.16 及以上的 8.0 版本，使用 InnoDB 和 utf8mb4 |
| Redis | 登录会话、关注关系、Feed、未读缓存，需要支持 Lua 脚本 |
| Nacos | 三个服务使用同一个服务注册中心 |
| Kafka | 业务事件和索引同步，单机开发可用一个 Broker |
| Elasticsearch | 项目使用 7.4.2 High Level REST Client，建议本地使用相同版本 |
| 短信服务、阿里云 OSS | 分别用于验证码和图片上传，使用自己的测试配置 |

后端主要依赖为 Spring Boot 2.1.8.RELEASE、Spring Cloud Greenwich.SR3、Spring Cloud Alibaba 2.1.0.RELEASE 和 MyBatis-Plus 3.4.2。版本以各模块的 `pom.xml` 为准。

### 2. 初始化 MySQL

在 MySQL 命令行中切换到空库后导入[建表脚本](database/knowledge_compilation.sql)。启动客户端时使用 UTF-8 编码，并确保当前目录为仓库根目录。

```sql
CREATE DATABASE knowledge_compilation
  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE knowledge_compilation;
SOURCE database/knowledge_compilation.sql;
```

**当前建表脚本还缺少评论实体使用的四个字段。** 对用该脚本新建且尚无评论数据的库，确认缺列后执行以下补充 SQL。字段名 `author_avatarUrl` 与当前 Java 映射一致。

```sql
ALTER TABLE article_comment
  ADD COLUMN author_nickname VARCHAR(64) NULL,
  ADD COLUMN author_avatarUrl VARCHAR(512) NULL,
  ADD COLUMN reply_to_user_nickname VARCHAR(64) NULL,
  ADD COLUMN reply_count BIGINT UNSIGNED NOT NULL DEFAULT 0;
```

再执行 `SHOW COLUMNS FROM activity_event LIKE 'is_deleted';` 检查动态表。若使用较早的脚本初始化**空库**且缺少该列，可执行以下语句。

```sql
ALTER TABLE activity_event
  ADD COLUMN is_deleted TINYINT UNSIGNED NOT NULL DEFAULT 0 AFTER visibility,
  ADD CONSTRAINT ck_activity_deleted CHECK (is_deleted IN (0, 1)),
  ADD INDEX idx_activity_actor_deleted_id (actor_user_id, is_deleted, id DESC),
  ADD INDEX idx_activity_action_target (actor_user_id, action_type, target_type, target_id, is_deleted);
```

已有数据库先备份并核对表结构。旧库缺少 `activity_event.is_deleted` 时，使用 `database/migrate_activity_event_is_deleted.sql` 迁移历史动态。该脚本还会根据当前关系回填删除标记，执行前暂停关注、点赞和收藏写入。若检出版本缺少脚本，先取得对应版本的迁移文件。已有评论的数据库还需按历史数据回填昵称、头像和根评论回复数。

`database/migrate_*.sql` 用于特定旧版本升级。新建库无需逐个执行。需要补齐历史大 V 文章和关注关系时，可按[回填脚本](database/backfill_verified_feed.sql)中的说明生成并核对 Redis 命令。

### 3. 创建 Elasticsearch 索引

首次写入数据前，在 Elasticsearch 控制台执行[文章索引脚本](database/create_article_index.http)。用户索引可使用下面的映射，注意用户字段使用下划线，文章字段使用驼峰。

```http
PUT /knowledge_compilation_users
{
  "mappings": {
    "properties": {
      "id": { "type": "keyword" },
      "nickname": { "type": "text", "fields": { "keyword": { "type": "keyword" } } },
      "phone": { "type": "keyword", "index": false },
      "avatar_url": { "type": "keyword", "index": false },
      "is_verified": { "type": "boolean" },
      "follower_count": { "type": "long" },
      "article_count": { "type": "long" },
      "account_status": { "type": "keyword" }
    }
  }
}
```

已有索引先检查 mapping。创建空索引不会自动导入 MySQL 中的历史数据。

### 4. 配置后端

三个模块默认启用 `dev`。在各模块的 `src/main/resources/` 下新建本地 `application-dev.yaml`，与已有的 `application.yaml` 同级。已有本地配置时按需补齐。不要把含真实凭据的文件提交到 Git。

#### User 与 Article

下面是 [User 配置](backend/Knowledge-Compilation-user/src/main/resources/application.yaml)的本地示例。设置环境变量 `KC_DB_USER`、`KC_DB_PASSWORD`。短信与 OSS 的示例值只用于占位，使用相关功能前需换成可用配置。

```yaml
knowledge-compilation-user:
  datasource:
    host: 127.0.0.1
    port: 3306
    database: knowledge_compilation
    username: ${KC_DB_USER}
    password: ${KC_DB_PASSWORD}
    driver-class-name: com.mysql.cj.jdbc.Driver
  redis:
    host: 127.0.0.1
    port: 6379
  cloud:
    nacos:
      discovery:
        server-addr: 127.0.0.1:8848
  elasticsearch:
    host: 127.0.0.1
    port: 9200
    scheme: http
  kafka:
    bootstrap-servers: 127.0.0.1:9092
    producer:
      key-serializer: org.apache.kafka.common.serialization.StringSerializer
      value-serializer: org.apache.kafka.common.serialization.StringSerializer
      acks: all
  threadpool:
    coreSize: 4
    maxSize: 8
    keepAliveTime: 60
  sms:
    host: https://sms.example.invalid
    path: /send
    method: POST
    appcode: ${KC_SMS_APPCODE:}
    smsSignId: ${KC_SMS_SIGN_ID:}
    templateId: ${KC_SMS_TEMPLATE_ID:}
  alioss:
    endpoint: ${KC_OSS_ENDPOINT:}
    access-key-id: ${KC_OSS_ACCESS_KEY_ID:}
    access-key-secret: ${KC_OSS_ACCESS_KEY_SECRET:}
    bucket-name: ${KC_OSS_BUCKET:}
```

配置 [Article 模块](backend/Knowledge-Compilation-Article/src/main/resources/application.yaml)时，将上面示例复制到该模块的 `application-dev.yaml`，把顶层键改为 `knowledge-compilation-article`，移除 `sms` 和 `alioss` 两段。两个服务应连接相同的业务库、Redis、Kafka 和 ES。

#### Gateway

[网关配置](backend/Knowledge-Compilation-GateWay/src/main/resources/application.yaml)中的路由使用 Nacos 服务名。下面的示例将网关端口设为 8081，与 Vite 默认代理一致。

```yaml
knowledge-compilation-gateway:
  server:
    port: 8081
  redis:
    host: 127.0.0.1
    port: 6379
    database: 0
    password: ${KC_REDIS_PASSWORD:}
    timeout: 3s
  cloud:
    nacos:
      discovery:
        server-addr: 127.0.0.1:8848
    gateway:
      user-uri: lb://Knowledge-Compilation-User
      user-path: /knowledge/compilation/user/**
      upload-path: /knowledge/compilation/common/upload
  auth:
    whitelist:
      - /knowledge/compilation/user/login
      - /knowledge/compilation/user/register
      - /knowledge/compilation/user/sendCode
```

如果 Redis 使用密码或非默认库，还需在 User 和 Article 的本地配置中设置 `spring.redis.password` 和 `spring.redis.database`，与网关保持一致。

### 5. 启动服务

先启动 MySQL、Redis、Nacos、Kafka 和 Elasticsearch，然后在根目录编译后端。

```sh
mvn -f backend/pom.xml compile
```

在 IDE 中导入 [backend/pom.xml](backend/pom.xml)，按下表顺序运行三个启动类，确认它们已在 Nacos 注册。当前 Maven 配置跳过了 Spring Boot 重新打包，本地开发建议直接运行启动类。

| 服务 | 启动类 | 本地端口 |
| --- | --- | --- |
| User | `KnowledgeCompilationUserApplication` | 8080 |
| Article | `KnowledgeCompilationArticleApplication` | 8083 |
| Gateway | `KnowledgeCompilationGateWayApplication` | 8081，取决于本地配置 |

后端通过 `NewTopic` 声明 Kafka 主题。若环境限制自动建主题，请按各服务的 `KafkaTopicConfig` 和 `KafkaConstant` 核对主题、分区及副本配置。消费者使用手动确认。

在另一个终端启动前端。

```sh
cd frontend
npm install
npm run dev
```

打开 [http://127.0.0.1:5173](http://127.0.0.1:5173)。需要修改网关地址时，复制 [frontend/.env.example](frontend/.env.example) 为 `frontend/.env.local`，设置 `API_TARGET` 后重启 Vite。

## 验证与测试

**首页检查**。无需登录即可通过网关获取文章列表。全新空库应返回业务码 200 和空的 `data.items`。

```sh
curl -X POST "http://127.0.0.1:8081/knowledge/compilation/article/list?page=1&size=20"
```

**业务联调**。准备两个测试账号，分别使用不同的浏览器会话。

1. 账号 A 在 `#/write` 发布文章，打开 `#/article/{id}` 检查正文和插图。等待 Kafka 消费后，在首页及搜索页确认文章出现。
2. 账号 B 关注 A，进入 `#/following` 检查关注流。A 打开 `#/notifications` 查看关注通知。
3. B 点赞、收藏并评论文章，确认 A 的消息角标变化，收藏通知保持匿名。B 取消操作后，确认对应动态从主页消失。

**自动化检查**。以下两组命令分别从仓库根目录执行。

```sh
cd frontend
npm test
npm run build
```

```sh
mvn -f backend/pom.xml test
```

前端构建产物在 `frontend/dist/`。部署时将 `/knowledge/` 反向代理至网关，并确保 `/knowledge/compilation/user/notifications/stream` 支持 SSE 长连接、关闭响应缓冲。

## 接口文档

前端通过 `Authorization: Bearer <token>` 访问需要登录的接口。首页和文章正文支持匿名阅读，搜索、关注流、评论和互动需要登录。客户端应将长 ID 保持为字符串，并原样传回游标。

| 功能 | 文档 |
| --- | --- |
| 本地开发与页面入口 | [前端说明](frontend/README.md) |
| 首页、用户搜索、文章搜索、关注和取关 | [搜索与关注](docs/search-api.md) |
| 编辑、发布与图片 | [发表文章](docs/article-publish-api.md) |
| 阅读正文、作者与插图 | [文章详情](docs/article-detail-api.md) |
| 根评论与回复 | [评论接口](docs/article-comments-api.md) |
| 未读、已读与实时推送 | [通知接口](docs/notification-api.md) |

工作区另有 `docs/user-auth-api.md`、`docs/user-home-api.md` 和 `docs/article-reactions-api.md`。若检出版本尚未包含这些文件，可对照 [UserController](backend/Knowledge-Compilation-user/src/main/java/com/wjh/knowledge/compilation/user/controller/UserController.java)、[ArticleController](backend/Knowledge-Compilation-Article/src/main/java/com/wjh/knowledge/compilation/article/controller/ArticleController.java) 和 [前端请求封装](frontend/src/api.js) 查看实际路径与字段。

## 常见问题

| 现象 | 排查方向 |
| --- | --- |
| 启动时报 `Could not resolve placeholder` | 核对当前模块的 `application-dev.yaml` 文件位置、顶层键和环境变量 |
| 网关返回 503 | 检查 Nacos 中的服务名、实例健康状态和网关路由，确认 Redis 可用 |
| 登录后仍返回 401 | 检查 Bearer 请求头，以及网关和 User 服务使用的 Redis 实例、库号与会话有效期 |
| 文章详情可读但搜索不到 | 检查 `article_publish_topic` 的消费情况、ES 索引名称和字段类型 |
| 评论接口报 `Unknown column` | 对照初始化步骤和 `ArticleComment` 实体核对四个补充字段 |
| 主页列表翻页异常 | 关注、粉丝列表的 `cursor` 与前端 `nextCursor` 尚未统一。点赞和收藏列表的分页数量与游标取值也需核对 |
| Maven 测试编译失败 | 网关的启动测试引用了 JUnit Jupiter，现有测试依赖主要使用 JUnit 4。文章详情测试的模拟方法也需与当前实现同步 |
