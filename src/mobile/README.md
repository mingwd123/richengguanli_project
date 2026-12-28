# dayline 移动端（src/mobile）

基于 Vue 3 + TypeScript + Vite + Pinia + Capacitor 的 iOS / Android 用户端 App。
实施依据：`计划/移动端App开发计划.md`（v2.0）。

## 当前进度（M0 / 阶段 5 主体页面）

- 工程骨架：Vite + Vue 3 + TS + Pinia + Router + Capacitor，通过 `@web` 别名复用用户端 `types` / `api` / `utils`，不复制业务逻辑。
- 认证：账号密码登录、邮箱验证码注册、忘记密码重置、修改密码；会话启动恢复、Token 单飞刷新、退出登录。
- Token 安全存储抽象（`src/platform/tokenStorage.ts`）：Access Token 仅内存；Refresh Token 原生端存 Capacitor Preferences，浏览器开发回退 localStorage。页面不得直接操作 localStorage。
- 路由守卫：未登录访问业务页先回登录页，登录后回跳原目标（深链接处理顺序见计划 §7.3）。
- 业务页面：首页、日程与月历、团队、团队任务（含执行人状态与重新分配）、通知与提醒、疲劳（调查/报表/设置）、工单、日历订阅、“我的”。
- 推送：客户端已接入 APNs / FCM，Token 登记到后端 `POST /api/v1/push/devices`（V34）；服务端实际投递尚未接入。
- 深链接 `dayline://` 与前后台生命周期已接入；Android 返回键与发布签名仍在计划中。
- 测试：`tests/` 下 7 个测试文件、26 个用例。

## 开发

日常界面评审默认打开[浏览器手机预览](http://127.0.0.1:5175/preview.html)。先按[本地启动说明](../../README.md#启动移动端浏览器预览)启动后端，从 `src/mobile` 目录执行以下命令。首次运行或依赖变更时安装两端依赖，平时只需最后一行。

```bash
npm --prefix ../web-user install
npm install
node ../../ops/mobile-preview.mjs
```

默认尺寸为 390 × 844，可在顶部切换尺寸和页面。界面重建范围与猫猫状态见[移动端 UI 重建计划](../../计划/已完成/移动端UI重建计划.md)。

### 检查与构建

```bash
npm run typecheck
npm run build      # 产物输出到 dist/
```

环境变量：`.env.development` 固化开发 API 地址；`.env.production` 必须配置 HTTPS API 域名。

## Android

```bash
npm run build
npx cap sync android  # 每次构建后同步
npx cap open android  # 用 Android Studio 打开运行
```

`android/` 工程已生成，不需要再执行 `cap add android`。

注意：Android 模拟器访问宿主机后端不能用 `127.0.0.1`，需将 `VITE_API_BASE_URL`
改为 `http://10.0.2.2:8080/api/v1`（模拟器）或宿主机局域网 IP（真机）后重新 build + sync。
生产构建必须使用 HTTPS（计划 §9 阶段 0 / §8.3）。

## iOS

iOS 平台目录与正式包需要 macOS + Xcode（计划 §12 风险表）：在 Mac 上执行
`npx cap add ios && npx cap sync ios` 后用 Xcode 打开。

## 目录

```text
src/
├── platform/    # TokenStorage、push、deepLink、lifecycle
├── stores/      # auth、unread、theme、toast
├── router/      # 24 条路由、登录守卫、深链接回跳
├── views/       # 登录注册、日程、团队任务、通知、疲劳、工单、订阅
├── components/  # ActionSheet、AppToast、StateBlock
├── layouts/     # MainLayout（底部五 Tab）
└── styles.css   # 移动基础样式（安全区域、44px 触控）
```
