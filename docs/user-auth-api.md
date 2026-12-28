# 用户登录注册接口对接文档

## 当前实现边界

前端位于 `frontend/`，采用 Vue 3 + Vite。首页 `/` 无需登录，暂时展示文章空状态；登录与注册使用弹窗。

| 功能 | 方法及路径（前缀为 `/knowledge/compilation/user`） | 当前后端状态 |
| --- | --- | --- |
| 发送短信 | `POST /sendCode` | `SendCodeController` 已实现，前端已按真实参数和返回格式适配 |
| 登录 | `POST /login` | 已实现，返回 token 和基础用户资料 |
| 注册 | `POST /register` | 已实现，接收 `RegisterRequestDTO` |
| 查询当前用户 | `GET /me` | 已实现，供登录后和刷新时加载用户资料 |
| 修改个人资料 | `PUT /me/profile` | 前端已接入，待后端实现 |
| 上传头像 | `POST /knowledge/compilation/common/upload`（完整路径） | `CommonController` 已实现，网关已配置转发 |
| 修改密码 | `PUT /me/password` | 前端已接入，待后端实现 |
| 退出登录 | `POST /logout` | 前后端已实现 |

## 通用约定

- 开发环境：前端 `http://127.0.0.1:5173`，Vite 代理 `/knowledge` 到网关 `http://127.0.0.1:8081`。可通过 `.env.local` 的 `API_TARGET` 修改。
- 正式环境：反向代理保持同源，启用 HTTPS。HTTP 请求超时 15 秒。
- 通用响应采用现有 `Result<T>`：`{"code":200,"msg":"成功","data":...}`；业务失败为 `code:0` 或其他非 200 数值。前端同时检查 HTTP 状态和业务码。
- HTTP 400 表示参数错误，401 表示会话失效，429 表示限流，5xx 表示服务异常。现有短信接口的业务异常仍是 HTTP 200 + `code:0`，前端已兼容。
- 用户 ID 在 JSON 中建议使用字符串，避免 BIGINT 超过 JavaScript 安全整数范围。
- 受保护接口使用 `Authorization: Bearer <token>`。前端将 token 存在当前标签页的 `sessionStorage` 中，以便刷新后恢复会话。密码和验证码仅暂存于表单。
- 登录签发的 token 初始有效期为 30 分钟。每次通过网关鉴权后，Redis 中该 token 的剩余有效期会重置为 30 分钟，客户端继续使用原 token。网关续期时长由 `knowledge-compilation-gateway.auth.token-idle-timeout-minutes` 配置。白名单请求不续期，已过期或已注销的 token 返回 HTTP 401。

## 1. 发送短信（已有接口）

`POST /knowledge/compilation/user/sendCode`

Content-Type：`application/x-www-form-urlencoded;charset=UTF-8`

请求体：`phone=13800000000`。后端使用 `@RequestParam String phone`，前端不会把此参数作为 JSON 发送。

成功示例：

```json
{"code":200,"msg":"验证码已发送","data":null}
```

失败示例：

```json
{"code":0,"msg":"发送短信验证码频率过高, 请稍后再试","data":null}
```

源码规则：验证码 6 位，保存在 `user:code:{phone}`，有效期 5 分钟；`user:code:limit:{phone}` 每 60000 毫秒允许一次请求。短信登录与注册共用此接口。前端发送成功后按手机号启动 60 秒倒计时，切换表单或刷新当前标签页后仍保留剩余时间。后端限流为最终依据。

注意：现有后端在调用短信供应商前记录限流，所以发送失败后立即重试也可能被限流；前端直接展示返回的 `msg`。

## 2. 登录

`POST /knowledge/compilation/user/login`，Content-Type：`application/json`。

密码登录：

```json
{"phone":"13800000000","loginType":"PASSWORD","password":"Example123"}
```

短信登录：

```json
{"phone":"13800000000","loginType":"SMS","code":"012345"}
```

`loginType` 为 `PASSWORD` 或 `SMS`。前端按模式仅提交对应的 password 或 code，不提交确认密码。密码登录不会套用注册密码强度规则。

成功响应包含 `data.token`，可附带 `data.user`。

```json
{"code":200,"msg":"登录成功","data":{"token":"example-token","user":{"id":"1","nickname":"知集用户"}}}
```

前端收到成功响应并校验 token 格式后保存凭证、关闭弹窗。仅返回 token 时，顶部显示默认用户名称。后端负责校验凭证、账号状态并消费已使用的短信验证码。

## 3. 注册（已有接口）

`POST /knowledge/compilation/user/register`，Content-Type：`application/json`。

```json
{"phone":"13800000000","password":"Example123","code":"012345"}
```

前端校验中国大陆 11 位手机号、6 位验证码、8–64 位且包含字母和数字的密码、两次密码一致。密码强度为本版拟定规则，后端必须同步校验。后端需校验手机号唯一性、验证码有效性，哈希密码，并在事务中创建 `user_account` 和 `user_stats`。

成功响应示例为 `{"code":200,"msg":"用户注册成功","data":null}`。注册成功后前端切换到密码登录，保留手机号并清空密码和验证码。

## 4. 查询当前用户

`GET /knowledge/compilation/user/me` 携带 Bearer token，无请求参数。网关校验 token 并传递用户身份，user 服务根据 `UserContext` 查询当前账号。用户服务应仅接受来自网关的外部流量转发。

```json
{"code":200,"msg":"查询成功","data":{"user":{"id":"1","nickname":"知集用户","avatarUrl":null,"bio":null,"verified":false}}}
```

缺少登录身份、账号被删除或禁用时返回 HTTP 401。前端在登录成功后查询资料，有已保存 token 时也会在页面加载后查询，公开首页可立即浏览。

## 5. 修改个人资料

`PUT /knowledge/compilation/user/me/profile`

请求使用 `Content-Type: application/json` 和 `Authorization: Bearer <token>`。前端将当前用户名下的 `GET /me` 返回的 `data.user.id` 作为 `userId` 提交。后端接收此字段后应与 `UserContext` 中的登录用户 ID 核对，不一致时返回 HTTP 403。

```json
{"userId":"1","nickname":"知集读者","avatarUrl":"https://example.com/avatar.jpg","bio":"喜欢阅读与写作"}
```

| 字段 | 类型 | 规则 |
| --- | --- | --- |
| `userId` | string | 必填，当前登录用户 ID。以字符串传输以保留 BIGINT 精度 |
| `nickname` | string | 必填，去掉首尾空白后 1–64 字 |
| `avatarUrl` | string 或 null | HTTP 或 HTTPS 图片地址，最多 512 字。传 `null` 清空 |
| `bio` | string 或 null | 个人简介，最多 500 字。传 `null` 清空 |

前端提交用户 ID 和三个资料字段。用户选择新头像后，保存时先调用上传接口，再把获得的 URL 作为 `avatarUrl` 提交。仅修改昵称或简介时沿用原头像，移除头像时传 `null`。后端返回更新后的资料，结构与 `GET /me` 一致。

```json
{"code":200,"msg":"资料已保存","data":{"user":{"id":"1","nickname":"知集读者","avatarUrl":"https://example.com/avatar.jpg","bio":"喜欢阅读与写作","verified":false}}}
```

字段校验失败返回 HTTP 400 或对应的非 200 业务码，`msg` 用于提示。

### 头像图片上传

请求 `POST /knowledge/compilation/common/upload`，携带 `Authorization: Bearer <token>`。使用 `multipart/form-data`，文件字段为 `file`，由浏览器生成 multipart boundary。头像表单接受不超过 1 MB 的 JPG、PNG 或 WebP 文件。

现有 `CommonController` 调用 `Result.success(upload)`，图片地址位于 `msg`：

```json
{"code":200,"msg":"https://example.com/8a123bcd.jpg","data":null}
```

前端也支持将地址放在字符串类型的 `data` 中。上传成功但保存资料失败时，保留本次上传地址，重新保存可复用该地址。

网关将此上传路径的 `POST` 请求转发至 `lb://Knowledge-Compilation-User`，并应用现有鉴权过滤器。

## 6. 修改密码

`PUT /knowledge/compilation/user/me/password`

请求使用 `Content-Type: application/json` 和 `Authorization: Bearer <token>`。

```json
{"oldPassword":"OldExample123","newPassword":"NewExample123"}
```

`oldPassword` 和 `newPassword` 都必填。新密码与原密码不同，长度为 8–64 位，至少含一个英文字母和一个数字，UTF-8 编码最多 72 字节。确认密码由前端校验。

后端先校验原密码，再哈希并保存新密码，使该用户已签发的登录 token 失效。原密码错误或新密码不合规时返回 HTTP 400 或非 200 业务码，例如 `{"code":400,"msg":"原密码不正确","data":null}`。

成功返回 `{"code":200,"msg":"密码已修改","data":null}`。前端清除本地会话，引导用户使用新密码重新登录。

## 7. 退出登录

`POST /knowledge/compilation/user/logout` 携带 `Authorization: Bearer <token>`，无请求体。网关校验后转发到 user 服务，user 服务删除 Redis 中本次请求携带的 token，返回 `{"code":200,"msg":"退出登录成功","data":null}`。前端清除本地 token 并显示登录入口。Redis 删除失败时接口返回 HTTP 503。

`/me` 和三个账号操作接口返回 HTTP 401 或业务码 401 时，前端清理已失效的本地凭证。退出遇到其他错误会保留当前登录状态并显示提示，用户可重试。

## 前端验收

1. 未登录打开 `/` 能直接看到文章空页面；关闭登录弹窗后仍可浏览。
2. 密码登录、短信登录、注册可切换；输入不合法时不发请求，错误字段有提示。
3. 短信请求为表单 phone；业务失败展示 msg，成功后启动 60 秒倒计时。
4. 倒计时跨登录/注册模式共享；手机号变化按各自发送时间计算。
5. 注册失败保留表单以便修正；成功切换登录并清空敏感字段。
6. 占位文本、网络错误、超时、非 200 业务码不会被当成登录成功。
7. 登出失败时不伪造成功；刷新后通过 `/me` 恢复会话。
8. 窄屏可操作；弹窗支持键盘焦点约束、Escape 关闭（提交中等待请求结束）。

自动测试：`cd frontend` 后运行 `npm test`；生产构建：`npm run build`。自动测试使用模拟请求，不调用真实短信供应商。
