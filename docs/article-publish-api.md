# 发表文章接口约定

发布成功后可用返回的字符串 ID 打开[文章详情](article-detail-api.md)，无需等待 ES 同步。

## 发布时更新用户文章数

`ArticleServiceImpl.publishArticle` 写入文章、正文、图片和初始统计后，通过 OpenFeign 调用 User 服务内部接口 `POST /internal/users/{authorId}/article-count/increment`。作者 ID 取自登录上下文，接口无请求体，仅允许受信服务访问。User 服务原子执行 `article_count = article_count + 1`，成功返回 HTTP 204，缺少统计记录返回 HTTP 404。RPC 抛错时 Article 服务回滚本地事务，不发布事件。

该 RPC 与文章写入分属两个事务。若用户服务已提交但响应丢失，或文章事务随后提交失败，需核对作者计数。不要对该增量接口执行无条件重试。

## 发布后的异步处理

文章事务提交后，按作者 ID 发送到 `article_publish_topic`。消费组为 `article_publish_topic_group`。接口成功表示文章已落库，异步处理可能稍后完成。

- 按 ID 查询文章，文章不存在时直接 ACK。消费线程通过 OpenFeign 调用 User 服务内部接口 `GET /internal/users/{authorId}/article-audience?cursor=0`。此路径不通过公开网关，部署时仅允许受信服务访问。响应包含作者的 `verified`、粉丝列表 `followers[{id}]` 和下一页 `nextCursor`。每页最多 500 人，游标为空时结束。
- 普通作者推送给所有粉丝。Redis 收件箱为 `user:follow:article:{粉丝ID}`，ZSet 成员为文章 ID，分值为发表时间的 Unix 毫秒数。每次写入后原子执行 `ZREMRANGEBYRANK key 0 -1001`，每个收件箱保留最新 1000 篇。
- 大 V 发文时，消费者只向作者的 `article:verified:{作者ID}` 写入一次 ZADD，不向粉丝收件箱推送。score 为发布时间毫秒，member 为左补零至 19 位的文章 ID，同毫秒按数字 ID 降序读取。重复消费会更新同一成员。该 ZSet 保留全部历史文章，ES 索引和文章计数照常更新。
- 以文章 ID 创建 ES 文章文档。文档已存在时保留已有的点赞数和评论数，继续同步作者文章数。
- 每次消费都调用 User 服务内部接口 `GET /internal/users/{authorId}/article-count`，读取 MySQL 中的 `user_stats.article_count`。成功返回 HTTP 200 和整数，统计记录不存在时返回 HTTP 404，消费失败并重试。用返回值覆盖 ES 用户文档的 `article_count`，成功后 ACK。
- 消费失败时保留已写入的 Redis 数据。重试时用相同的文章 ID 和发布时间执行 ZADD，重复消费不会重复增加文章数。
- 消费失败最多尝试 3 次，随后转入 `article_publish_topic.DLT`。排除故障后将原消息按作者 ID 重新投递到发布主题。

文章表结构见[文章库建表脚本](../database/knowledge_compilation_article.sql)。

## 前端入口

前端入口为 `#/write`。登录后可编辑、预览、上传并提交。所有请求携带 `Authorization: Bearer <token>`。作者 ID 从可信登录上下文获取，客户端不传作者、发布时间或统计数据。

## 1. 上传封面和插图

复用 [公共图片上传接口](user-auth-api.md#头像图片上传)。点击发表时先校验文章，再按封面、正文展示顺序逐个上传。预览使用浏览器本地地址，不发请求。无图片时跳过此步骤。

`POST /knowledge/compilation/common/upload`

使用 `multipart/form-data`，每次提交一个二进制字段 `file`。前端沿用头像限制，每张图片大于 0 字节且不超过 1 MiB，支持 JPEG、PNG、WebP。服务端也应校验大小与真实图片类型。

```json
{"code":200,"msg":"https://cdn.example.com/articles/a.jpg"}
```

支持从字符串类型的 `data` 或 `msg` 读取 HTTP(S) 完整地址，最多 512 字符。图片路径直接使用该地址。某张上传失败时停止发布，保留编辑内容及已上传的地址，当前编辑页重试时复用。

## 2. 发布文章

`POST /knowledge/compilation/article/publish`，请求类型为 `application/json`。网关通过默认过滤器 `TokenValidate` 鉴权，将 `/knowledge/compilation/article/**` 原样转发到 `lb://Knowledge-Compilation-Article`，通过 `X-User-Context` 传递登录上下文。

```json
{
  "title": "第一次徒步",
  "summary": "从山脚到观景台的路线记录",
  "body": "从南门出发。\n沿溪流上行。\n到达观景台。",
  "coverImagePath": "https://cdn.example.com/articles/cover.jpg",
  "bodyImages": [
    {"afterLine": 2, "sortOrder": 0, "imagePath": "https://cdn.example.com/articles/a.jpg"},
    {"afterLine": 2, "sortOrder": 1, "imagePath": "https://cdn.example.com/articles/b.jpg"}
  ]
}
```

| 字段 | 约束与存储 |
| --- | --- |
| title | 必填，去除首尾空白后 1–200 字符，写入 article.title |
| summary | 可选，去除首尾空白后最多 500 字符，未填写传 null |
| body | 必填，不能全为空白。按纯文本存入 article_content.body，保留缩进和空行，不解析 HTML 或 Markdown |
| coverImagePath | 可选，上传得到的地址，无封面传 null，写入 article.cover_image_path |
| bodyImages | 数组，无插图传 []，每个元素对应一条 article_body_image 记录 |
| afterLine | 整数，0 表示文首，1 至正文总行数表示在对应行之后插入。换行统一为 LF，包含空行和末尾空行，屏幕自动折行不计 |
| sortOrder | 同一位置从 0 开始按选择顺序连续递增的整数。位置和序号在一篇文章中联合唯一 |
| imagePath | 必填，上传返回的图片地址。允许同图多次出现 |

服务端应校验图片地址属于允许的存储来源，并校验行号、序号与字段长度。在同一事务内写入文章、正文、插图、初始统计及必要的同步事件，提交成功后返回。阅读时按 `after_line ASC, sort_order ASC` 排序。示例中的两张图片按 a、b 顺序显示在第二行和第三行之间。

### 成功响应

```json
{"code":200,"msg":"发表成功","data":{"id":"9007199254740993"}}
```

`data.id` 为新文章 ID，使用正整数的十进制字符串，避免 JavaScript 精度丢失。前端仅在收到有效 ID 后展示成功页。

### 失败响应

```json
{"code":400,"msg":"图片位置超出正文行数","data":null}
```

HTTP 或业务码 401 表示登录失效，在当前编辑页用原账号重新登录可继续编辑。参数错误返回 400，无权限返回 403，服务异常返回 500。错误文案通过 `msg` 返回。前端发布中禁用重复提交，不自动重试。请求超时或成功响应缺少有效 ID 时，需先确认发布结果，当前协议未提供幂等保证。
