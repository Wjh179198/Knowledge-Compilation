# 文章详情

正文下方的[点赞与收藏](article-reactions-api.md)和[评论与回复](article-comments-api.md)独立加载。任一请求失败都不影响阅读正文。登录后通过单独的互动状态接口回显按钮，切换账号或操作后无需重复读取正文。

`GET /knowledge/compilation/article/{id}`

详情页地址为 `#/article/{id}`。首页、搜索、关注列表和发布成功页都可进入。游客可以阅读文章正文，详情请求不携带凭证。搜索、关注流、发文以及查看和发表评论或回复均需登录。

路径参数 `id` 是正整数的十进制字符串，需在 Java Long 正数范围内。无查询参数和请求体。前端保留字符串形式，避免大整数精度丢失。

## 成功响应

HTTP 200。详情读取 MySQL 中的完整正文和插图，不依赖 ES 索引同步。每次成功读取时，服务端将 `article_stats.view_count` 原子加一并返回更新后的统计，刷新页面也会计数。

```json
{
  "code": 200,
  "msg": "获取文章详情成功",
  "data": {
    "id": "9007199254740993",
    "authorId": "42",
    "authorNickname": "林舟",
    "authorAvatarUrl": null,
    "title": "用 Redis 实现关注列表",
    "summary": "如何按发布时间合并不同作者的文章？",
    "publishedAt": "2026-12-20T08:30:00Z",
    "coverImagePath": "https://cdn.example.com/cover.jpg",
    "body": "先读取收件箱。\n再合并大 V 的文章。",
    "bodyImages": [
      { "afterLine": 1, "sortOrder": 0, "imagePath": "https://cdn.example.com/inbox.jpg" }
    ],
    "viewCount": 128,
    "likeCount": 24,
    "favoriteCount": 12,
    "commentCount": 8
  }
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id`、`authorId` | string | 文章和作者 ID |
| `authorNickname`、`authorAvatarUrl` | string | 作者当前昵称和头像，头像可为 null |
| `title`、`summary` | string | 标题、摘要，摘要可为 null 或空字符串 |
| `publishedAt` | string | ISO 8601 UTC 时间，页面按浏览器本地时区显示 |
| `coverImagePath` | string 或 null | 封面地址，独立于正文图片 |
| `body` | string | 纯文本全文，按 LF 换行，空行参与行号计算，HTML 作为文字显示 |
| `bodyImages` | array | 无图时返回空数组，按 `afterLine` 和 `sortOrder` 升序排列 |
| `viewCount`、`likeCount`、`favoriteCount`、`commentCount` | integer | 阅读、点赞、收藏、评论次数 |

每个插图对象中的 `afterLine` 为 0 时图片位于文首，为 N 时位于第 N 行后。同一位置按整数 `sortOrder` 从小到大排列，`imagePath` 为 HTTP(S) 图片地址。

## 失败响应

文章已删除、正文缺失、作者不存在或账号被禁用时返回 HTTP 404。依赖服务异常时返回 HTTP 503，详情页提供重试入口。

```json
{"code":404,"msg":"文章不存在或已下架","data":null}
```

## 服务间调用

Article 服务通过 Feign 调用 User 服务内部接口 `GET /internal/users/{authorId}/article-author`。正常账号返回仅含 `nickname` 和 `avatarUrl` 的对象，账号不存在或被禁用时返回空对象。此接口不通过公开网关。
