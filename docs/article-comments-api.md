# 文章评论与回复

文章详情页独立加载评论。游客只能阅读正文，登录后可查看和发表根评论及回复。文章详情见[文章详情接口](article-detail-api.md)。

| 操作 | 方法与路径 | 登录要求 |
| --- | --- | --- |
| 查看评论或回复 | `GET /knowledge/compilation/article/{articleId}/comments` | 必须携带 `Authorization: Bearer <token>` |
| 发表评论或回复 | `POST /knowledge/compilation/article/{articleId}/comments` | 必须携带 `Authorization: Bearer <token>` |

网关和文章服务均校验登录状态。文章、用户、评论 ID 均为正整数的十进制字符串，保留长 ID 精度。时间为 ISO 8601 UTC 字符串。计数为非负整数。

## 查看评论或回复

| 查询参数 | 必填 | 说明 |
| --- | --- | --- |
| `size` | 否 | 默认 20，范围 1 至 50，前端固定传 20 |
| `rootCommentId` | 否 | 省略时只返回顶层评论，传入本文章顶层评论 ID 时返回该楼全部层级的回复，不含顶层评论自身 |
| `cursor` | 否 | 首屏省略，后续原样传入上次返回的 `nextCursor`，每个楼层独立翻页 |

```http
GET /knowledge/compilation/article/42/comments?size=20
Authorization: Bearer <token>
```

```json
{
  "code": 200,
  "msg": "查询成功",
  "data": {
    "items": [
      {
        "id": "301",
        "articleId": "42",
        "authorId": "7",
        "authorNickname": "林舟",
        "authorAvatarUrl": null,
        "content": "同一毫秒的文章怎么排序？",
        "createdAt": "2026-12-20T08:30:00.123Z",
        "parentCommentId": null,
        "rootCommentId": null,
        "replyToUserId": null,
        "replyToNickname": null,
        "replyCount": 2
      }
    ],
    "hasMore": false,
    "nextCursor": null
  }
}
```

展开该楼请求 `GET /knowledge/compilation/article/42/comments?size=20&rootCommentId=301`。返回结构相同，回复对象见下方发布示例。首次展开时加载，收起后保留已加载内容。

顶层评论和回复都按 `created_at DESC, id DESC` 排序。游标为最后一条已返回记录的 `创建时间毫秒:评论ID`。下一页只取创建时间更早或同毫秒且数字 ID 更小的记录。多查一条判断 `hasMore`，有下一页时必须返回有效且前进的游标。末页返回 `nextCursor: null`，空列表返回 `items: []`、`hasMore: false`。

## 发表评论或回复

```http
POST /knowledge/compilation/article/42/comments
Authorization: Bearer <token>
Content-Type: application/json

{"content":"按文章 ID 降序。","parentCommentId":"302"}
```

顶层评论请求示例为 `{"content":"同一毫秒的文章怎么排序？","parentCommentId":null}`。

- `content` 为纯文本，去除首尾空白后 1 至 1000 个 Unicode 码点，保留内部换行。页面按纯文本显示。
- `parentCommentId` 为直接回复目标，顶层评论传 null。服务端从登录身份获取评论者，校验目标文章存在、父评论属于该文章。回复时将父评论作者作为被回复人，根 ID 取父评论的 `rootCommentId` 或父评论自身 ID。
- 服务端在同一事务中插入评论并增加 `article_stats.comment_count`。响应返回完整评论和更新后的文章评论总数，前端直接展示，无需重新请求文章详情。

下例中评论 302 属于楼层 301。回复 302 时，新回复仍显示在楼层 301 下。

```json
{
  "code": 200,
  "msg": "发表成功",
  "data": {
    "comment": {
      "id": "303",
      "articleId": "42",
      "authorId": "9",
      "authorNickname": "小雨",
      "authorAvatarUrl": null,
      "content": "按文章 ID 降序。",
      "createdAt": "2026-12-20T08:34:00.000Z",
      "parentCommentId": "302",
      "rootCommentId": "301",
      "replyToUserId": "8",
      "replyToNickname": "远山",
      "replyCount": 0
    },
    "commentCount": 3
  }
}
```

| 字段 | 说明 |
| --- | --- |
| `authorId`、`authorNickname`、`authorAvatarUrl` | 评论者 ID、昵称和头像。头像可空。前端根据文章作者 ID 标记“作者” |
| `parentCommentId`、`rootCommentId` | 直接父评论 ID、顶层评论 ID。顶层评论两者均为 null |
| `replyToUserId`、`replyToNickname` | 直接被回复人的 ID 和昵称。顶层评论两者均为 null |
| `replyCount` | 顶层评论下的全部回复数，包含对回复的回复。回复本身返回 0 |
| `commentCount` | 整篇文章的评论与回复总数，与详情页统计口径一致 |

## 错误处理

使用统一响应，例如 `{"code":401,"msg":"请重新登录","data":null}`。

| 状态码 | 场景 |
| --- | --- |
| 400 | ID、游标、页大小或正文非法，跨文章回复，或传入的根评论实际为回复 |
| 401 | 读取或发表时未登录、令牌无效或已过期 |
| 404 | 文章、根评论或直接回复目标不存在 |
| 503 | 服务暂时不可用 |

列表失败时保留已展示内容，沿用原游标重试。发布期间禁用提交按钮，网络失败不自动重发，建议先确认评论是否已发布。
