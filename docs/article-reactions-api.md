# 文章点赞与收藏

本文约定前端需要的 Article 服务接口。主页列表的路径、权限和游标见[收藏与点赞文章列表](user-home-api.md#收藏与点赞文章列表)。

## 请求

统一前缀为 `/knowledge/compilation/article`。以下请求均携带 `Authorization: Bearer <token>`，服务端从登录上下文识别操作者。路径参数 `articleId` 为正整数的十进制字符串。无请求体和查询参数。

| 方法 | 路径 | 含义 |
| --- | --- | --- |
| GET | `/{articleId}/reactions` | 查询当前用户对该文章的点赞、收藏状态及最新计数 |
| PUT | `/{articleId}/like` | 点赞 |
| DELETE | `/{articleId}/like` | 取消点赞 |
| PUT | `/{articleId}/favorite` | 收藏 |
| DELETE | `/{articleId}/favorite` | 取消收藏 |

游客通过[公开详情接口](article-detail-api.md)读取正文和统计，点击按钮时打开登录窗口。登录成功后查询一次互动状态。查询及写入互动都不增加阅读量。个性化结果不应被其他用户复用，建议响应头使用 `Cache-Control: private, no-store`。

## 成功响应

成功时返回 HTTP 200。只有 `GET /{articleId}/reactions` 同时返回点赞和收藏信息，供详情页初始化两个按钮。

```json
{
  "code": 200,
  "msg": "查询成功",
  "data": {
    "articleId": "9007199254740993",
    "liked": true,
    "favorited": false,
    "likeCount": 25,
    "favoriteCount": 12
  }
}
```

点赞和取消点赞仅返回 `articleId`、`liked`、`likeCount`。PUT 成功后 `liked` 为 true，DELETE 成功后为 false。

```json
{
  "code": 200,
  "msg": "点赞成功",
  "data": { "articleId": "9007199254740993", "liked": true, "likeCount": 25 }
}
```

收藏和取消收藏仅返回 `articleId`、`favorited`、`favoriteCount`。PUT 成功后 `favorited` 为 true，DELETE 成功后为 false。

```json
{
  "code": 200,
  "msg": "取消收藏成功",
  "data": { "articleId": "9007199254740993", "favorited": false, "favoriteCount": 12 }
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `articleId` | string | 与请求路径一致的文章 ID |
| `liked` | boolean | 当前登录用户是否仍点赞该文章 |
| `favorited` | boolean | 当前登录用户是否仍收藏该文章 |
| `likeCount` | integer | 文章当前点赞总数，非负 |
| `favoriteCount` | integer | 文章当前收藏总数，非负 |

## 写入规则

- PUT 保证关系存在，DELETE 保证关系不存在。点赞和收藏相互独立。重复请求返回成功及当前状态，不重复增减计数，不刷新原关系的创建时间。
- 仅在关系实际新增时记录动态。点赞使用 `actionType=2`、`visibility=1`，收藏使用 `actionType=3`、`visibility=0`。两者均使用 `targetType=1`，`targetId` 和 `articleId` 均为文章 ID。
- 如果接入[消息中心](notification-api.md)，新增点赞对应类型 4，新增收藏对应类型 5。收藏通知匿名，不向作者披露收藏者身份。对自己的文章操作、重复请求及取消操作不产生新通知。
- 取消成功后从相应的当前关系列表移除文章。Article 服务调用 User 服务内部接口 `DELETE /internal/users/{userId}/articles/{articleId}/activities/{actionType}`，将该用户对此文章的对应动态标记为 `is_deleted=1`。仅允许文章点赞（2）和收藏（3）。重复删除不报错，保留历史通知。再次点赞或收藏按新的操作时间排序。

## 错误与重试

失败示例为 `{"code":404,"msg":"文章不存在或已下架","data":null}`。参数无效返回 400，未登录或凭证失效返回 401，禁止操作返回 403，文章不存在或不可见返回 404，服务暂不可用返回 503。

写入成功后，前端只更新本次操作对应的按钮和计数，另一项保持不变。请求失败时保留上次成功的状态，允许重新查询。若取消请求超时，可安全重试相同的 DELETE。HTTP 或业务码 401 时清除过期会话，文章正文仍可阅读。
