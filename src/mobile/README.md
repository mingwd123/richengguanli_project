# dayline 移动端（src/mobile）

基于 Vue 3 + TypeScript + Vite + Pinia + Capacitor 的 iOS / Android 用户端 App。
实施依据：`计划/移动端App开发计划.md`（v2.0）。

## 当前进度（M0 / 阶段 1）

- 工程骨架：Vite + Vue 3 + TS + Pinia + Router + Capacitor，通过 `@web` 别名复用用户端 `types` / `api` / `utils`，不复制业务逻辑。
- 登录链路：账号密码登录、邮箱验证码注册、忘记密码重置；会话启动恢复、Token 单飞刷新、退出登录。
- Token 安全存储抽象（`src/platform/tokenStorage.ts`）：Access Token 仅内存；Refresh Token 原生端存 Capacitor Preferences，浏览器开发回退 localStorage。页面不得直接操作 localStorage。
- 路由守卫：未登录访问业务页先回登录页，登录后回跳原目标（深链接处理顺序见计划 §7.3）。

## 开发

```bash
npm install
npm run dev        # 浏览器预览（127.0.0.1:5174），默认 API http://127.0.0.1:8080/api/v1
npm run typecheck
npm run build      # 产物输出到 dist/
```

环境变量：`.env.development` 固化开发 API 地址；`.env.production` 必须配置 HTTPS API 域名。

## Android

```bash
npm run build
npx cap add android   # 首次生成 android/ 工程
npx cap sync android  # 之后每次构建后同步
npx cap open android  # 用 Android Studio 打开运行
```

注意：Android 模拟器访问宿主机后端不能用 `127.0.0.1`，需将 `VITE_API_BASE_URL`
改为 `http://10.0.2.2:8080/api/v1`（模拟器）或宿主机局域网 IP（真机）后重新 build + sync。
生产构建必须使用 HTTPS（计划 §9 阶段 0 / §8.3）。

## iOS

iOS 平台目录与正式包需要 macOS + Xcode（计划 §12 风险表）：在 Mac 上执行
`npx cap add ios && npx cap sync ios` 后用 Xcode 打开。

## 目录

```text
src/
├── platform/    # TokenStorage 等原生能力抽象
├── stores/      # 认证等移动端状态（业务 store 在阶段 2 复用 @web）
├── router/      # 路由与登录守卫 / 深链接回跳
├── views/       # 登录、注册、忘记密码、首页占位
└── styles.css   # 移动基础样式（安全区域、44px 触控）
```
