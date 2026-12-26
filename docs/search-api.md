# 搜索接口

前端首页的搜索框按用户昵称查询。搜索结果默认打开「用户」，可切换到「文章」空页。登录后可查看关注关系并在结果中关注或取关。本页记录搜索和关注功能的对接约定。

## 关注作者的文章流

点击顶部「关注」进入 `#/following`。游客看到登录入口，登录后自动加载。首页热门文章仍允许匿名访问。

`POST /knowledge/compilation/article/feed?size=20`

请求头必须包含 `Authorization: Bearer <token>`。服务端从登录上下文取得当前用户 ID。请求无正文，参数放在 URL 查询串中。

| 参数 | 类型 | 约定 |
| --- | --- | --- |
| `size` | integer | 每页 1–50 条，前端固定为 20 |
| `cursor` | string | 首次进入和刷新时省略。加载更多时原样传回上一页的 `nextCursor`，由前端进行 URL 编码 |

### 成功响应

以下为每页一条时的示例。文章字段与下方文章搜索一致。

```json
{
  "code": 200,
  "msg": "成功",
  "data": {
    "items": [
      {
        "id": "9007199254740993",
        "authorId": "42",
        "authorNickname": "林舟",
        "title": "用 Redis 实现关注列表",
        "summary": "如何按发布时间合并不同作者的文章？",
        "articlePrefix": "当用户关注一位作者时，如何补齐最近发表的文章？",
        "coverImagePath": null,
        "publishedAt": "2026-12-20T08:30:00Z",
        "likeCount": 24,
        "commentCount": 8,
        "favoriteCount": 12
      }
    ],
    "hasMore": true,
    "nextCursor": "1797755400000:9007199254740993"
  }
}
```

### 合并与分页

1. 合并普通作者的 Redis 收件箱（保留最新 1000 条）和读取时拉取的大 V 文章，按文章 ID 去重。
2. 按发布时间降序，同一毫秒内按文章 ID 的数值降序。游标指向本页最后一篇候选文章。下一页只取发布时间更早，或时间相同且 ID 更小的文章。
3. 去重后多取一篇候选文章判断 `hasMore`。为 true 时，`nextCursor` 必须是与本次游标不同的非空字符串，即使 `items` 为空也可继续翻页。最后一页返回 `hasMore: false` 和 `nextCursor: null`。
4. 加载下一页失败时保留已展示文章，重试沿用原游标。刷新从第一页重新加载，成功后替换旧列表。退出登录时清空当前列表。

### 失败响应

页大小或游标无效时业务码为 400，未登录或凭证过期为 401，服务不可用为 503。沿用 `Result<T>`，例如 `{"code":401,"msg":"请先登录","data":null}`。

### 服务端读取流程

Article 服务并行读取普通作者收件箱 `user:follow:article:{用户ID}` 和关注的大 V 集合 `user:follow:verified:{用户ID}`。通过 Redis Pipeline 批量读取各大 V 的 `article:verified:{作者ID}`，每位作者取最多 `size + 1` 条，翻页时另取游标所在毫秒的记录并过滤已展示的 ID。两路共用 `发布时间毫秒:文章ID` 游标。

大 V 集合或文章 ZSet 为空时直接按空结果处理，不回查 MySQL。首次上线或 Redis 数据丢失时，用 [历史回填脚本](../database/backfill_verified_feed.sql) 生成并导入 Redis 命令。回填期间须确保 MySQL 会话时区与发文服务一致，回填关注关系时应暂停关注和取关写入，避免旧关系被重新加入。

每页最多调用一次 ES MultiGet，仅查询前 `size` 篇候选文章。缺失文档直接跳过，不补查。详情查询不再核对关注关系或账号状态。取关后，Redis 清理完成前仍可能看到该作者的文章。删除文章在 ES 同步完成后生效。

## 搜索用户

`POST /knowledge/compilation/user/search`

网关通过已有的 User 路由转发搜索请求。游客可以直接搜索，响应中的 `relationship` 为 `null`。登录后前端携带 `Authorization: Bearer <token>`，网关验证后透传 `X-User-Context`。无效凭证返回 HTTP 401。

| 查询参数 | 类型 | 约定 |
| --- | --- | --- |
| `keyword` | string | 必填。去除首尾空白后长度为 1–64，按昵称匹配。前端按已提交的关键词高亮昵称中匹配的文字 |
| `page` | integer | 必填，页码从 1 开始 |
| `size` | integer | 必填，每页条数 1–50，当前前端固定请求 20 |

搜索最多提供前 10,000 条结果。每页 20 条时最多可翻到第 500 页，触及上限时 `hasMore` 为 `false`。请求偏移量已达到上限时直接返回空结果。

后端从 `knowledge_compilation_users` 搜索，支持 `nickname` 分词匹配和 `nickname.keyword` 子串匹配。子串匹配按原始大小写查找，例如搜「集用」可以命中「知集用户」。仅返回 `account_status = 1` 的用户，按相关度降序排列，同分按字符串 `id` 升序排列。手机号属于账号数据，公开接口只返回下面的结果字段。

登录后，User 服务从 Redis 读取当前用户的关注集合，并从 MySQL 批量查询本页哪些用户关注了当前用户，合并计算每条结果的 `relationship`。

## 成功响应

HTTP 200，复用项目的 `Result<T>` 结构。

```json
{
  "code": 200,
  "msg": "成功",
  "data": {
    "items": [
      {
        "id": "9007199254740993",
        "nickname": "知集用户",
        "avatarUrl": null,
        "isVerified": true,
        "followerCount": 128,
        "articleCount": 12,
        "relationship": "MUTUAL"
      }
    ],
    "hasMore": false
  }
}
```

- `id` 必须是字符串，保留 MySQL BIGINT 的精度。
- `avatarUrl` 为 HTTP(S) 图片地址或 `null`，无头像时前端显示昵称首字符。
- `isVerified` 为布尔值。两项计数为非负整数。
- `relationship` 始终返回，取值如下。
- `hasMore` 为布尔值，表示当前查询能否继续请求下一页。无匹配结果或请求页超出可用范围时返回 `items: []` 和 `hasMore: false`。

| `relationship` | 含义 | 前端状态 | 操作 |
| --- | --- | --- | --- |
| `NOT_FOLLOWING` | 双方均未关注 | 未关注 | 关注 |
| `FOLLOWING` | 当前用户单向关注对方 | 已关注 | 取关 |
| `FOLLOWER` | 对方单向关注当前用户 | 对方已关注你 | 回关 |
| `MUTUAL` | 双方互相关注 | 互关 | 取关 |
| `SELF` | 当前用户本人 | 本人 | 无 |
| `null` | 游客搜索 | 无 | 点击关注时打开登录窗口 |

## 失败响应

参数不合法返回 HTTP 400。搜索服务或 ES 暂不可用时返回 HTTP 503。响应使用非 200 业务码和可直接展示的 `msg`。

```json
{
  "code": 400,
  "msg": "请输入 1–64 字符的用户昵称",
  "data": null
}
```

## 关注或取关用户

以下接口由 User 服务实现，通过网关访问。

| 操作 | 方法和路径 |
| --- | --- |
| 关注 | `PUT /knowledge/compilation/user/{userId}/follow` |
| 取关 | `DELETE /knowledge/compilation/user/{userId}/follow` |

两个接口都需要 `Authorization: Bearer <token>`。路径参数 `userId` 为目标用户 ID，按十进制字符串传递。请求无需正文，操作者取自已验证的登录上下文。

### 请求示例

```http
PUT /knowledge/compilation/user/9007199254740993/follow
Authorization: Bearer <token>
```

```http
DELETE /knowledge/compilation/user/9007199254740993/follow
Authorization: Bearer <token>
```

### 成功响应

两种操作都返回 HTTP 200 和 `Result<FollowResult>`，其中 `data` 包含以下字段。

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `relationship` | string | 操作完成后，当前用户与目标用户的关系 |
| `followerCount` | integer | 操作完成后目标用户的实际粉丝数 |

| 操作 | 当前关系 | 操作后的关系 |
| --- | --- | --- |
| 关注 | `NOT_FOLLOWING` | `FOLLOWING` |
| 回关 | `FOLLOWER` | `MUTUAL` |
| 取关 | `FOLLOWING` | `NOT_FOLLOWING` |
| 取关 | `MUTUAL` | `FOLLOWER` |

关注关系和计数在同一个 MySQL 事务中写入，提交后发送 Kafka 消息。ES 的粉丝数异步更新，搜索接口的计数可能短暂落后于关注操作的响应。

关注时在同一事务写入关注动态。取关成功删除关系后才扣减双方计数、删除对应关注动态并安排发送消息。重复取关返回当前关系和粉丝数。

关注成功示例。

```json
{
  "code": 200,
  "msg": "关注成功",
  "data": {
    "relationship": "MUTUAL",
    "followerCount": 129
  }
}
```

从互关状态取关成功的示例。

```json
{
  "code": 200,
  "msg": "取关成功",
  "data": {
    "relationship": "FOLLOWER",
    "followerCount": 128
  }
}
```

### 错误响应与前端行为

| HTTP 状态 | 场景 |
| --- | --- |
| `400` | 目标 ID 无效或目标是本人 |
| `401` | 缺少有效凭证 |
| `404` | 目标用户不存在 |
| `503` | 服务暂不可用 |

失败响应使用 `Result`，`code` 为非 200 值，`msg` 为可展示的提示，`data` 为 `null`。前端等待请求期间禁用该行按钮。成功后按响应更新该行，失败时保留原状态并在该行显示原因，操作可以重试。收到 HTTP 或业务码 `401` 时，前端清除失效会话。

### 关注关系、粉丝数和 Feed 同步

MySQL 事务提交后，以被关注用户 ID 为 Kafka key 发送到 `user_follow_topic`。消息示例为 `{"followerId":"1","followeeId":"2","type":"1"}`，其中 1 表示关注，0 表示取关。无需 eventId 或关注事件表。

消费者读取最新的 `user_stats.follower_count` 覆盖 ES 粉丝数，按当前关注关系增删 Redis 关注集合成员。关注普通作者时按文章 ID 降序遍历其全部文章，每批最多 500 条。大 V 统一在读取 Feed 时拉取，关注时不回填。取关任何作者（含大 V）时，按相同方式分批拉取全部文章 ID 并从收件箱移除对应成员。

每位用户的 `user:follow:article:{followerId}` 以文章 ID 为成员，发布时间的 Unix 毫秒值为分数。回填与新文章推送均在同一条 Lua 脚本中完成写入和裁剪，所有作者合计保留最新 1000 篇。取关清理后不会自动补回此前淘汰的文章。

同步成功后才确认消息，重试耗尽的消息进入 `user_follow_topic.DLT`。生产端发送失败会记录日志，没有事件表自动补发。修复故障后可用原双方 ID 和操作类型重新投递，触发当前状态同步。
