# 用户主页接口约定

本页定义用户主页的 GET 接口。请求经过网关，除文章列表使用 Article 服务的完整路径外，其余接口路径前缀为 `/knowledge/compilation/user`。客户端发送 `Authorization: Bearer <token>`，服务端从网关提供的登录上下文识别访问者。路径中的 `userId` 为主页所属用户。所有 ID 按十进制字符串传输，时间使用带时区的 ISO 8601 字符串。

| 前端地址 | 接口 | 用途 |
| --- | --- | --- |
| `#/user/3` | `/{userId}/home` | 主页资料与实时统计 |
| `#/user/3` 或 `#/user/3/articles` | `/knowledge/compilation/article/author/{userId}` | 作者发表的文章 |
| `#/user/3/following` | `/{userId}/following` | 该用户关注的人 |
| `#/user/3/followers` | `/{userId}/followers` | 关注该用户的人 |
| `#/user/3/activities` | `/{userId}/activities` | 对访问者可见的动态 |
| `#/user/3/collections` | `/{userId}/collections` | 仅本人可见的收藏文章 |
| `#/user/3/liked-articles` | `/{userId}/liked-articles` | 点赞过且仍可阅读的文章 |

打开本人或他人主页时，前端并行加载资料和首批文章。点击文章数或「文章」标签可回到文章列表。主页文章总数取自资料接口的 `articleCount`。编辑本人资料复用现有个人资料接口，关注与取关复用[搜索页关注接口](search-api.md)。

## 主页资料

`GET /knowledge/compilation/user/3/home`

```json
{
  "code": 200,
  "msg": "查询成功",
  "data": {
    "id": "3",
    "nickname": "山间笔记",
    "avatarUrl": null,
    "bio": "记录阅读与写作。",
    "isVerified": true,
    "followingCount": 12,
    "followerCount": 86,
    "articleCount": 7,
    "relationship": "MUTUAL"
  }
}
```

三个计数为非负整数。昵称必填，头像和简介允许为 null。认证标记为布尔值。关系从访问者角度计算，`SELF` 表示本人，`NOT_FOLLOWING` 表示双方未关注，`FOLLOWING` 表示仅访问者关注对方，`FOLLOWER` 表示仅对方关注访问者，`MUTUAL` 表示互关。响应只返回公开资料，不能包含电话、密码等私有信息。

## 列表分页

### 作者文章列表（前端已接入，后端待实现）

`GET /knowledge/compilation/article/author/{userId}`

需要登录，无请求体。按路径中的作者 ID 查询该作者已发表且对访问者可见的文章，排除已删除的文章。列表请求不增加文章阅读量。点击卡片进入[文章详情](article-detail-api.md)。

| 参数 | 位置 | 约定 |
| --- | --- | --- |
| `userId` | 路径 | 必填，主页所属作者的正整数 ID |
| `size` | 查询串 | 必填，1–50，前端每次请求 20 条 |
| `cursor` | 查询串 | 首次省略，后续原样传回上一页的 `nextCursor`，按 URL 查询参数编码 |

首屏请求为 `GET /knowledge/compilation/article/author/3?size=20`。以下成功响应以 `size=1` 为例。

```json
{
  "code": 200,
  "msg": "获取作者文章成功",
  "data": {
    "items": [
      {
        "id": "9007199254740995",
        "authorId": "3",
        "authorNickname": "林舟",
        "title": "用 Redis 实现关注列表",
        "summary": "如何按时间合并文章？",
        "articlePrefix": "先读取收件箱，再合并作者的文章。",
        "coverImagePath": null,
        "publishedAt": "2026-12-20T08:30:00Z",
        "likeCount": 24,
        "commentCount": 8,
        "favoriteCount": 12
      }
    ],
    "hasMore": true,
    "nextCursor": "1797755400000:9007199254740995"
  }
}
```

下一页示例为 `GET /knowledge/compilation/article/author/3?cursor=1797755400000%3A9007199254740995&size=20`。

- 卡片字段与[文章搜索结果](search-api.md)一致，`authorId` 必须与路径中的用户 ID 一致。摘要为空时展示正文前缀，封面可为 null。
- 每页都精确匹配主页作者的 `authorId`，按发布时间降序，同一毫秒按 ES 的 `id` 字段（keyword）字典序降序。游标格式为 `发布时间毫秒:文章ID`，使用上一页最后一篇的排序值进行 `search_after` 分页。
- 服务端多取一条判断 `hasMore`。还有数据时，以本页最后一条候选记录生成新的非空游标。最后一页返回 `hasMore: false` 和 `nextCursor: null`。没有文章时返回 `{"items":[],"hasMore":false,"nextCursor":null}` 作为 `data`。
- 客户端按文章 ID 去重，失败重试沿用原游标。切换作者、栏目或登录账号后从首屏重新加载。

### 关注和粉丝列表使用游标分页

两个接口均不传 `page`。请求参数如下。

| 参数 | 类型 | 约定 |
| --- | --- | --- |
| size | integer | 必填，1–50，前端固定为 20 |
| cursor | string | 可选，正整数的十进制字符串。首次请求省略，加载更多时原样传回本列表上一批的 nextCursor |

| 列表 | 首次请求 | 加载更多 |
| --- | --- | --- |
| 粉丝 | `GET /knowledge/compilation/user/3/followers?size=20` | `GET /knowledge/compilation/user/3/followers?cursor=831027&size=20` |
| 关注 | `GET /knowledge/compilation/user/3/following?size=20` | `GET /knowledge/compilation/user/3/following?cursor=986532&size=20` |

以下示例以 `size=1` 展示关注列表首批响应。粉丝列表采用相同结构。

```json
{
  "code": 200,
  "msg": "查询成功",
  "data": {
    "items": [
      { "id": "8", "nickname": "林溪", "avatarUrl": null, "bio": "写一点技术笔记。", "isVerified": false }
    ],
    "hasMore": true,
    "nextCursor": "986532"
  }
}
```

列表项的 `id` 是用户 ID，点击成员即可进入其主页。游标使用关注关系表的主键 `user_follow.id`，与成员 ID 分开传递。

1. 关注列表按 `follower_id = userId` 筛选，返回 followee_id 对应的用户。粉丝列表按 `followee_id = userId` 筛选，返回 follower_id 对应的用户。
2. 首批按 `user_follow.id DESC` 查询。后续批次附加 `user_follow.id < cursor`，即使上一批末尾的关系已被删除也可以继续查询。建议分别使用联合索引 `(follower_id, id)` 和 `(followee_id, id)`。
3. 过滤不可见记录后取 `size + 1` 条。若有多余记录，返回前 size 条、`hasMore: true` 和最后一条实际返回记录的关系 ID 字符串。额外记录只用于判断是否还有数据。批量获取用户资料时保留关系顺序。
4. 末批返回 `hasMore: false`、`nextCursor: null`，空列表同时返回 `items: []`。非法游标返回 400。前端切换用户、栏目或登录态后重新请求首批，失败重试沿用原游标。刷新后可看到新增关系。

### 用户动态使用游标分页

首次请求省略 `cursor`，加载更多时原样传入上一批的 `data.nextCursor`。两次请求均不传 `page`。`size` 必填，范围为 1–50，前端每次请求 20 条。

| 操作 | 请求 |
| --- | --- |
| 首次加载 | `GET /knowledge/compilation/user/3/activities?size=20` |
| 加载更多 | `GET /knowledge/compilation/user/3/activities?cursor=101&size=20` |

动态游标取自 `activity_event.id`，以正整数的十进制字符串传输。服务端按 `actor_user_id = userId`、`is_deleted = 0` 和访问者可见范围过滤，加载更多时加上 `id < cursor`，再按 `id DESC` 取 `size + 1` 条。非法游标返回 400。

取关、取消文章点赞或取消收藏后，对应动态的 `is_deleted` 设为 1，本人和其他用户均无法在动态列表中看到该条记录。历史通知保留。再次操作会生成新的动态，原记录保持已删除。接口无需返回删除标记。

以下用 `size=1` 展示首批响应。事件 ID 为 `"101"`，被关注用户 ID 为 `"8"`，下一批从事件 ID 小于 101 的动态开始。

```json
{
  "code": 200,
  "msg": "查询成功",
  "data": {
    "items": [
      {
        "id": "101",
        "actionType": 7,
        "targetType": 3,
        "targetId": "8",
        "targetUser": {
          "id": "8",
          "nickname": "林溪",
          "avatarUrl": "https://example.com/avatar/8.jpg",
          "isVerified": true,
          "bio": "记录生活，分享技术。",
          "relationship": "NOT_FOLLOWING"
        },
        "articleId": null,
        "targetTitleSnapshot": "林溪",
        "contentExcerptSnapshot": null,
        "createdAt": "2026-12-20T10:20:00+08:00"
      }
    ],
    "hasMore": true,
    "nextCursor": "101"
  }
}
```

若查询结果超过 `size` 条，只返回前 `size` 条，`hasMore` 为 true，`nextCursor` 取最后一条实际返回的动态 ID。后续游标必须严格递减。末批返回 `hasMore: false` 和 `nextCursor: null`，无动态时 `items` 为空数组。前端按动态 ID 去重，失败重试沿用原游标，切换用户、栏目或登录态时重新加载首批。

id 是动态事件 ID。actionType 沿用 ActivityTypeEnum，1 发文、2 点赞文章、3 收藏、4 评论文章、5 回复、6 点赞评论、7 关注。targetType 沿用 ActivityTargetType，1 文章、2 评论、3 用户。targetId 指向对应对象。articleId、标题快照和内容摘要允许为空，快照使用纯文本。服务端只向本人返回 visibility=0 的动态，收藏动态固定仅本人可见。查看他人主页时只返回 visibility=1 的公开动态。

#### 关注动态的目标用户

当 `actionType=7` 且 `targetType=3` 时，服务端在每条动态中返回 `targetUser`。建议按本批次的 targetId 去重后批量查询当前公开资料和关注关系。其他动态可省略该字段。

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| targetUser.id | string | 被关注用户的 ID，与 targetId 一致。动态本身的 id 仅用于分页和去重 |
| targetUser.nickname | string | 当前昵称 |
| targetUser.avatarUrl | string 或 null | 头像地址，缺失或加载失败时显示昵称首字 |
| targetUser.isVerified | boolean | 是否显示大 V 标识 |
| targetUser.bio | string 或 null | 个人简介，为空时不显示 |
| targetUser.relationship | string | 当前登录用户与被关注用户之间的实时关系 |

例如，用户 1 查看用户 3 的动态，动态内容是用户 3 关注了用户 8。`relationship` 描述用户 1 与用户 8 的关系。点击头像或昵称进入用户 8 的主页，操作按钮调用[关注与取关接口](search-api.md)，目标 ID 为 8。

| relationship | 按钮 | 请求 |
| --- | --- | --- |
| NOT_FOLLOWING | 关注 | `PUT /knowledge/compilation/user/8/follow` |
| FOLLOWER | 回关 | `PUT /knowledge/compilation/user/8/follow` |
| FOLLOWING、MUTUAL | 取消关注 | `DELETE /knowledge/compilation/user/8/follow` |
| SELF、缺失或未知 | 隐藏 | 不发送请求 |

操作成功后，同一列表中该用户的所有卡片同步更新关系。操作失败时保留原状态并显示错误信息。旧动态缺少 `targetUser` 或其 ID 与 `targetId` 不一致时，沿用动态快照和主页链接，不显示操作按钮。

### 收藏与点赞文章列表

| 请求示例 | 登录后的访问权限 | 操作时间字段 |
| --- | --- | --- |
| `GET /knowledge/compilation/user/3/collections?size=20` | 仅用户 3 本人 | `favoritedAt` |
| `GET /knowledge/compilation/user/3/liked-articles?size=20` | 本人及其他登录用户 | `likedAt` |

访问他人主页时前端隐藏收藏入口。直接打开他人收藏页也不请求列表。服务端必须独立校验登录用户 ID 与路径中的 `userId`，越权读取收藏返回 403。

两种列表都使用游标分页，原点赞列表的 `page` 参数由 `cursor` 取代。首批省略 `cursor`，`size` 范围 1–50，前端每次请求 20 条。以下为收藏列表的响应示例，点赞列表将 `favoritedAt` 换成 `likedAt`，其余字段相同。

```json
{
  "code": 200,
  "msg": "获取收藏文章成功",
  "data": {
    "items": [
      {
        "id": "52",
        "authorId": "42",
        "authorNickname": "林溪",
        "title": "一次搜索性能优化记录",
        "summary": "记录从定位慢查询到调整索引的过程。",
        "coverImagePath": null,
        "publishedAt": "2026-12-19T12:00:00Z",
        "likeCount": 8,
        "favoriteCount": 3,
        "commentCount": 1,
        "favoritedAt": "2026-12-20T08:30:00Z"
      }
    ],
    "hasMore": true,
    "nextCursor": "1797755400000:9007199254740995"
  }
}
```

- `id` 为文章 ID，`authorId` 为实际作者 ID，作者可与主页用户不同。`summary`、`coverImagePath` 可为空。三个计数是非负整数。`publishedAt` 为文章发布时间，`favoritedAt` 或 `likedAt` 为主页用户本次操作时间。
- 按主页用户过滤 `article_favorite` 或 `article_like` 的当前关系，排除已取消、已删除及无权阅读的文章。按关系表 `created_at DESC, id DESC` 排序，游标格式为 `操作时间毫秒:关系主键`。同一毫秒内按关系主键数值降序。
- 后续请求示例为 `GET /knowledge/compilation/user/3/collections?cursor=1797755400000%3A9007199254740995&size=20`。查询 `created_at < t OR (created_at = t AND id < relationId)`，游标对应的关系被取消后仍能继续翻页。非法游标返回 400。
- 取 `size + 1` 条可见记录判断是否还有更多。还有数据时，使用本页最后一条实际返回的关系生成 `nextCursor`。末页返回 `hasMore: false` 和 `nextCursor: null`，空列表返回 `items: []`。
- 前端按文章 ID 去重，翻页失败保留原游标。本人可在列表中直接[取消收藏或点赞](article-reactions-api.md)，成功后移除该条，失败保留原条目。其他人只能查看可见文章。

## 异常响应

沿用 Result 结构，失败时 code 非 200、msg 为可展示的错误说明、data 为 null。建议参数错误使用 400，无权限使用 403，用户不存在使用 404。HTTP 或业务码 401 时前端清除过期会话，重新登录后仍停留在目标主页。其他失败允许重试，分页失败保留已加载的数据。
