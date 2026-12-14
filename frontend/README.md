# 知集前端

Vue 3 + Vite。公开首页为文章空页面；右上角“登录 / 注册”打开账号弹窗，提供密码登录、短信登录和注册。

在此目录运行：

```sh
npm install
npm run dev
```

访问 http://127.0.0.1:5173 。开发服务器将 `/knowledge` 代理至 `http://127.0.0.1:8080`。需要修改目标时，将 `.env.example` 复制为 `.env.local` 后设置 `API_TARGET`。

```sh
npm test
npm run build
```

构建产物为 `dist/`。生产环境需由反向代理将 `/knowledge/` 转发到 user 服务或网关；Vite 开发代理不会打包进静态产物。使用 HTTPS，并使前端与 API 保持同源。

短信请求已按现有 `SendCodeController` 适配。登录、注册、会话恢复、退出目前按文档中的待实现契约调用，不会模拟登录成功。测试使用模拟响应，不会发送真实短信。

详细参数、返回值、会话方案和现有后端阻塞问题见 [接口文档](../docs/user-auth-api.md)。
