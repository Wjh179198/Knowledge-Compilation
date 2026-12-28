# 消息中心接口

前端路由为 `#/notifications`。以下为前端与 User 服务的接口约定。顶部「消息」显示未读数量，超过 99 显示 99+。游客打开消息中心看到登录入口，登录后自动加载。

## 通用约定

所有路径前缀为 `/knowledge/compilation/user/notifications`。五个接口均要求请求头 `Authorization: Bearer <token>`。网关校验登录，User 服务从用户上下文取接收者 ID。请求不接受客户端指定的接收者 ID，查询和更新必须限制为当前用户。

| 方法 | 相对路径 | 用途 |
| --- | --- | --- |
| GET | 空路径 | 消息列表 |
| GET | `/unread-count` | 当前未读总数 |
| PUT | `/{id}/read` | 单条已读 |
| PUT | `/read-all` | 全部已读 |
| GET | `/stream` | SSE 实时通知 |

除 SSE 外，响应使用 JSON 包装 `{code, msg, data}`，成功业务码为 200。所有 ID 使用十进制字符串，时间使用 ISO 8601 UTC，数量为非负整数。以下请求均无请求体。

## 1. 列表

```http
GET /knowledge/compilation/user/notifications?size=20
Authorization: Bearer <token>
```

| 参数 | 说明 |
| --- | --- |
| `size` | 默认 20，范围 1 至 50，前端传 20 |
| `cursor` | 首屏省略，下一页原样传入上次的 nextCursor，使用 URL 编码 |

```json
{
  "code": 200,
  "msg": "查询成功",
  "data": {
    "items": [
      {
        "id": "9007199254740993",
        "eventId": "812",
        "notificationType": 6,
        "actorUserId": "7",
        "actorNickname": "林舟",
        "actorAvatarUrl": null,
        "articleId": "42",
        "targetTitleSnapshot": "用 Redis 实现关注流",
        "contentExcerptSnapshot": "同一毫秒发布的文章如何排序？",
        "readAt": null,
        "createdAt": "2026-12-20T08:30:00.123Z"
      }
    ],
    "hasMore": false,
    "nextCursor": null
  }
}
```

- `id` 是 notification.id，用于列表去重和标记已读。`eventId` 是关联动态的主键。通过 notification.event_id 关联 activity_event 获取标题、摘要和行为人，再查询行为人当前昵称和头像。所有摘要和标题均为纯文本。
- `readAt` 为 null 表示未读，已读时返回首次阅读时间。打开列表不会自动标记已读。点击目标链接会尝试标记该条已读，再进入相应页面。
- `notificationType` 使用通知类型枚举，与动态的 action_type 分开。文章不可用时返回空 articleId，用户不可用时允许行为人信息为空。前端不为缺失目标生成跳转链接。
- 列表按 notification.created_at DESC、notification.id DESC 排序。游标采用最后一条实际返回记录的 `时间戳毫秒:通知ID`。下一页取更早的记录，时间相同时仅取数字 ID 更小的记录。查 size + 1 条判断是否还有下一页。hasMore 为 true 时必须返回非空、前进的 nextCursor。末页 nextCursor 为 null。空列表 items 为 []。

| notificationType | 含义 | 展示与跳转 |
| --- | --- | --- |
| 1 | 被关注 | actorUserId 对应的用户主页，articleId 为空 |
| 2 | 评论被回复 | 回复摘要，跳转至 articleId 对应的文章详情 |
| 3 | 评论被点赞 | 跳转至所属文章 |
| 4 | 文章被点赞 | 跳转至被点赞文章 |
| 5 | 文章被收藏 | 匿名显示“有人收藏了你的文章”，跳转至文章 |
| 6 | 文章被评论 | 评论摘要，跳转至文章详情 |

关注成功并提交事务后，被关注者收到类型 1 的通知。actorUserId 是关注者 ID，eventId 是本次关注动态 ID。重复关注、事务回滚和取关不发送通知。取关保留已产生的历史通知，之后重新关注会产生新的动态和通知。

收藏动态为私密，服务端应将类型 5 的 actorUserId、actorNickname、actorAvatarUrl、contentExcerptSnapshot 置为 null，避免向接收者披露收藏者身份。当前通知数据只支持定位文章，不要求返回新评论 ID。

## 2. 未读数

```http
GET /knowledge/compilation/user/notifications/unread-count
Authorization: Bearer <token>
```

```json
{"code":200,"msg":"查询成功","data":{"unreadCount":3}}
```

统计当前用户 read_at IS NULL 的全部通知。Redis 未读集合 `user:notification:{receiverUserId}` 的成员为通知主键。命中时使用 SCARD 计数。缓存缺失、过期、不可用或为旧版无过期时间的集合时，从 MySQL 读取总数。未读为 1 至 1000 条时按需回填，缓存 10 分钟。更大的集合在冷启动时直接使用数据库索引计数，不限制通知列表的条数。前端登录、打开或刷新消息列表、窗口重新获得焦点和 SSE 重连时会查询。

## 3. 单条已读

```http
PUT /knowledge/compilation/user/notifications/9007199254740993/read
Authorization: Bearer <token>
```

仅更新当前用户拥有的未读通知，设置 read_at，并从未读集合移除对应通知 ID。重复请求返回成功，保留首次阅读时间。不存在或不属于当前用户的通知统一返回 404。

```json
{"code":200,"msg":"已读","data":{"unreadCount":2}}
```

## 4. 全部已读

```http
PUT /knowledge/compilation/user/notifications/read-all
Authorization: Bearer <token>
```

范围覆盖当前用户执行批量更新时的所有未读通知，包括未加载的分页。更新后清除该用户的未读缓存，返回数据库中的剩余未读总数。新通知可并发入库，因此返回数量可能大于零。重复请求应成功。

```json
{"code":200,"msg":"全部已读","data":{"unreadCount":0}}
```

## 5. 实时通知

```http
GET /knowledge/compilation/user/notifications/stream
Authorization: Bearer <token>
Accept: text/event-stream
```

认证成功后返回 HTTP 200，响应类型为 `text/event-stream`，使用 UTF-8 编码。响应包含 `Cache-Control: no-cache, no-store` 和 `X-Accel-Buffering: no`。网关和反向代理需要支持流式转发，读取超时应大于心跳间隔。每条事件以空行结束。认证失败在建流前返回 HTTP 401。前端使用 Fetch 流，在请求头发送令牌。

```text
:connected

event: notification
data: {"type":"NOTIFICATION","action":"NEW","notificationId":"9007199254740993","unreadCount":3}

event: notification
data: {"type":"NOTIFICATION","action":"READ","notificationId":"9007199254740993","unreadCount":2}

event: notification
data: {"type":"NOTIFICATION","action":"READ_ALL","notificationId":null,"unreadCount":0}

: ping

```

- 单机部署时，User 服务在进程内按用户维护连接，首次建连立即返回注释帧。新增通知或已读状态发生变化时向接收者的所有在线页面发送事件。重复投递和重复已读不会再次推送。
- type 固定为 NOTIFICATION。action 为 NEW（新增）、READ（单条已读）或 READ_ALL（全部已读）。notificationId 是字符串形式的通知主键，全部已读时为 null。unreadCount 是推送时从 MySQL 查询的该用户未读总数。前端用该值替换角标数字，已读事件同时更新已加载的列表。
- 服务端每 20 秒发送一次注释心跳，心跳和推送前检查 Redis 登录会话，不续期。会话过期时关闭连接。前端连续 60 秒未收到数据会断开并重连，退避间隔从 2 秒逐步增加至 30 秒。退出或切换账号时关闭旧连接。重新建连收到 HTTP 401 后停止重连并清除登录态。
- 用户停留在消息中心时，新事件提示点击刷新，保留当前阅读位置。离线消息通过列表和未读数接口补齐，SSE 无需重放历史消息。

## 错误处理

```json
{"code":401,"msg":"登录状态已失效，请重新登录。","data":null}
```

| 状态码 | 含义 |
| --- | --- |
| 400 | 页大小、游标或通知 ID 无效 |
| 401 | 未登录或会话过期 |
| 404 | 通知不存在或不属于当前用户 |
| 503 | 服务暂时不可用 |

列表加载失败时保留现有记录和游标，支持重试。已读操作成功后才更新标记。实时连接失败时仍可手动刷新列表。
