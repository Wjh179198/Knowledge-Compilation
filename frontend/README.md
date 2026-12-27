# 知集前端

Vue 3 + Vite。公开首页展示热门文章，可分页加载，详见[首页文章和搜索接口](../docs/search-api.md)。右上角“登录 / 注册”打开账号弹窗，提供密码登录、短信登录和注册。

点击「写文章」进入 `#/write`，登录后可编辑纯文本、插入图片、设置封面和摘要并预览。内容仅保留在当前编辑页。图片复用公共上传接口，文章发布通过网关转发至 Article 服务，详见[发表文章接口约定](../docs/article-publish-api.md)。

在此目录运行：

```sh
npm install
npm run dev
```

访问 http://127.0.0.1:5173 。开发服务器将 `/knowledge` 代理至本机网关 `http://127.0.0.1:8081`。需要修改网关地址时，将 `.env.example` 复制为 `.env.local` 后设置 `API_TARGET`。

```sh
npm test
npm run build
```

构建产物为 `dist/`。生产环境需要反向代理将 `/knowledge/` 转发到网关。Vite 开发代理仅在开发环境生效。

登录从 `data.token` 读取凭证，随后调用 `GET /me` 获取当前用户资料。刷新页面时也通过该接口恢复状态。点击顶部用户名可编辑资料、修改密码或退出。退出时由 user 服务注销当前 token。

编辑资料可选择本地头像图片。保存资料时会先通过网关调用 `POST /knowledge/compilation/common/upload`。

详细参数、返回值和 token 约定见 [接口文档](../docs/user-auth-api.md)。

顶部「消息」进入 `#/notifications`。登录后可查看未读数、分页浏览通知、标记单条或全部已读。实时连接和后端字段见[消息中心接口](../docs/notification-api.md)。

登录后从账号菜单进入「我的主页」，也可点击搜索结果中的头像或昵称查看对方主页。点击关注数或粉丝数查看成员列表。主页使用 `#/user/{id}` 地址，默认展示作者发表的文章，点击卡片可阅读全文。本人可查看收藏并直接取消收藏或点赞，其他登录用户可查看公开的点赞列表。接口、分页及动态的可见范围见[用户主页接口约定](../docs/user-home-api.md)。

文章正文下方提供[点赞与收藏](../docs/article-reactions-api.md)按钮。登录后显示当前状态，再次点击可取消。
