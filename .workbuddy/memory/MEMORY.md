# Dayliane 项目长期记忆

## 环境与启动

- 后端测试用 `./mvnw.cmd`（`mvn` 不在 PATH），先 `export JAVA_HOME="D:\JDK(java)"`、`PATH="/d/JDK(java)/bin:$PATH"`。
- MySQL `root`/`mysql`，库 `dayline`，`jdbc:mysql://localhost:3306`；客户端 `C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe`。
- Flyway dev/prod 均开启，**重启后端即应用迁移**；测试 profile 关闭，走 `src/test/resources/schema-test.sql`。真实 MySQL 迁移测试需 `DAYLIANE_TEST_MYSQL_URL`/`_USERNAME`/`_PASSWORD`，缺则跳过。
- **沙箱从 Bash 启动后端会被注入 `SERVER_PORT=0`**（`env -u` 无效），必须传参数：`cd src/backend && ./mvnw.cmd spring-boot:run -Dspring-boot.run.arguments=--server.port=8080`
- 端口：后端 8080、用户端 5173、管理端 5174、桌面端 1420；前端直连 8080。

## 迁移与工单模块（V29 起）

- **当前迁移最高 V33**：V30 admin_observability、V31 admin_workflows（10-02「管理端视图更新」）、V32 疲劳时长与冷启动、V33 team_setting（10-03）。新增一律顺延，别再用 V30–V32。
- 工单开关在 `ticket_setting`（默认 FALSE），超管在管理端「工单管理」切换；关闭时用户工单接口返回 503 + `TICKET_FEATURE_DISABLED`。通知 type='ticket'，用户通知列表/未读数有内置过滤（改 SQL 别丢 `USER_NOTIFICATION_VISIBILITY`）。
- **团队开关在 `team_setting`（默认 TRUE，与工单相反——团队是既有在用模块）**，超管在管理端「团队管理」页切换；关闭时 503 + `TEAM_FEATURE_DISABLED`，`GET /api/v1/teams/settings` 例外。**拦截在用户端 Controller 层（TeamController + TeamTaskController 共 34 个端点）而非 Service 层**——`TeamTaskService` 同时服务管理端运维接口，Service 层拦会误伤管理端。联动：团队通知过滤、首页/日历聚合返回空、团队提醒作废、ICS 不导出、首页统计卡**与「团队任务」区块及文案**、提醒页来源筛选项、侧栏「团队」「团队任务」隐藏（**桌面与移动端「更多」菜单都要过滤**）。
- ⚠️ **别把用户自建的「团队」日程分组当成团队模块**：它是 `task_group` 里的个人日程分组，不随开关隐藏（用户已确认）；**截图圈出的"团队相关"要先查数据归属再动手**。
- 附件存 `dayliane.ticket.storage-dir`（默认 `./data/tickets`），生产必须挂宿主卷；multipart 上限 11MB/13MB。限流为进程内滑动窗口（`TicketRateLimiter`），仅单实例。
- **待补部署缺口（未修）**：① `docker-compose.yml` 未给 backend 挂附件卷、未透传 `DAYLIANE_TICKET_STORAGE_DIR`；② `deploy/spa-nginx.conf` 无 `client_max_body_size` → Docker 内用户端经容器 Nginx 反代上传，默认 1MB 会让大截图 413。

## 仓库安全（2026-09-23 排查，未清理完）

远端 `ssh://git@ssh.github.com:443/mingwd123/richengguanli_project.git` 是 **public 仓库**，`main` 已同步，历史一律视为已公开。已公开：① **`src/backend/data/tickets/**` 63 张用户真实上传 PNG（70MB，最该处理）**；② `测试团队账号密码.md`（统一密码 `Abc12345`，生产若可用即风险）；③ 三张 `*-zoom.png`（只是 SSH **公钥**与指纹，风险低）；④ `.workbuddy/memory/*.md` 与 `skills/**/SKILL.md`（含本机 MySQL 口令）；⑤ `Dayliane-timeline.exe`、2 个 log。
`.gitignore` 已于 09-23 更新，但**对已跟踪文件无效**：约 75 个文件仍在索引里，需 `git rm --cached` 后提交；彻底抹除需 `filter-repo`/BFG 重写历史 + force push。

## 疲劳算法与界面口径（2026-10-02；阶段 1–3 + F7/F9/F10 已实施）

- 默认五档权重 **1/2/3/5/8**，默认容量 18（含义＝75 分对应的负荷），算法 version 2，容量限幅 5–60。
- **分数 = 负荷 × 75 ÷ 容量**，封顶 100。档位 <50 舒适 / <70 较满 / <85 较疲劳 / <100 高负荷 / ≥100 可能过载；提醒从 ≥70 起（severity 1/2/3）。
- 负荷：计划＝当天全部未取消日程权重和；已完成＝完成日按完成疲劳权重 + 每日进度（`progress_delta/100 × 当时权重`）。**进度型到 100% 时不再补写整项完成负荷**（防重复）。team 完成疲劳只进 `teamCompletedLoad`，不进个人模型与预警。
- 入模（`model_eligible`）：当天有已完成个人日程负荷>0、21:30 起 **72h** 内提交、未换时区、无强外部因素（等级 2 或「身体不适」「存在未记录任务」）；轻度因素（等级 1）权重 0.5；退化自评（近 30 条同分档 ≥90% 或连续 7 条相同）再 ×0.5。
- 门槛（10-02 下调）：容量校准**第 3 条**起（前 3 次步长 ±5%，之后 ±10%）；权重拟合 **≥21 条、跨度 ≥21 天、每档 ≥2 天**；权重幅度 **±45%**、严格递增。阈值经 `FatigueModelCalibrator` 访问器暴露，**前端不得写死**。阶段：<3 基础估算 / 3 起 校准中 / ≥21 条且跨度 ≥20 天 已个性化。
- **对外只讲「分」**：主指标 0–100 分、「单日承受上限 = 100 分」；界面**不得出现「容量」与 75**；「点」只在负荷明细出现且必须带锚点（1 点 ≈ 4.2 分；容量 18 点 = 75 分，100 分 = 24 点）。
- 后端已提供 `limitScore`(100)、`history[].completedScore`、`profile.learningProgress`（含 `lowInformation`）；**别再让前端用 `capacity75` 推百分比**。
- 说明入口 `components/FatigueLevelIntro.vue` 接在 `MainLayout.vue` 的 `.title-line`，**仅 `/schedules`**；面板不出现权重倍数。
- **关键事实**：个人日程的「完成疲劳」是完成时对**预计等级的快照复制**（只有团队任务由执行人手选）→ 判断「是否用户标注」必须看 `schedule.fatigue_level_source`，不能看 `completedFatigueLevel != null`。
- V32 新增列：`schedule.expected_minutes` / `fatigue_level_source`、`fatigue_survey.duration_snapshot`、`user_fatigue_profile.initial_capacity_source`、`fatigue_daily_summary.capacity_snapshot`；时长推断等级按 ≤15/30/60/120 分钟分档；初始精力自评 `POST /fatigue/profile/initial-capacity`（12/18/26）。
- **尚未实施**：F8（完成率折算与提醒降级，待确认）、时区标记「可覆盖」（需产品入口）、F6 用途 C（时长进容量候选，需过验证门）。计划：`计划/疲劳计量优化与冷启动修复计划.md`。
- **已知缺陷（2026-10-02 核对发现，未修）**：初始精力自评**不可撤回**。`setInitialCapacity` 只在 `valid_survey_days=0` 且未锁定时可用，而 `resetModelState` 重置了 `capacity_75=18` 却**没有清 `initial_capacity_source`** → 一旦选过（12/18/26），设置页「先给上限一个起点」面板永不再现，连「重置个性化模型」也救不回来，用户无法改选。修法：重置时一并把 `initial_capacity_source` 置 null。
- 注意 `resetModelState` 的工作方式：把已有调查标成 `model_eligible=false` / `learning_weight=0` / `ineligible_reason='model_reset'`（**记录保留但不再参与学习**），而不是删数据。

## 前端结构约定

- `src/desktop` 经 vite 别名 `@web` 复用 `src/web-user/src`（改 web-user 桌面端自动继承）；桌面端自有组件在 `src/desktop/src/components`，样式 `src/desktop/src/desktop.css`。
- 「新建日程」的真实表单是 `SchedulesPage.vue` 的内联 `<form>`；`components/ScheduleForm.vue` 是**无人引用的死组件**。
- 共用样式在 `src/web-user/src/style.css`；`.modal-panel label { display: grid }` 会覆盖组件 flex，弹窗内自定义 label 要显式提权。
- **多根节点（fragment）组件不能在父组件 scoped 样式里用类名控制布局**（scope 只落到 fragment 锚点）：用 `:deep()`，或 `inheritAttrs: false` + 显式绑 `attrs.class`。
- **「待办 + 累计进度 100%」是可达状态**，面板必须给「标记完成」入口；逻辑在 `utils/helpers.ts` 的 `progressCompletionActionLabel` / `progressSubmitDialogTitle` / `isProgressComplete`（web 与桌面共用）。

## 配色与设计系统（2026-09-22 核实）

- **以 `style.css` 中 `/* Dayliane 2.0 visual system */`（约行 461 起的 `:root`）为准**，更靠后、优先级更高，是实际渲染的那套；文件前段（行 18–156）的 `#2f80ed` 旧蓝大多已被覆盖，**别拿旧蓝当主色**。
- 令牌：主色 `#0b8f86`（深 `#08766f`）、浅底 `#e2f4f1`/`#edf8f6`；页面底 `#f3f7f7`；**卡片与浮层底色 = `--surface`（亮 `#ffffff`、暗 `#17201f`）**、次级底 `#edf4f3`；边框 `#dbe6e4`/软 `#e8efee`/强 `#cbd9d7`；文字 `#11201f`（标题）/`#22302f`/`#4c605e`/`#70817f`；语义 danger `#d94c62`、warning `#b87014`、success `#17805b`。有 `[data-theme="dark"]`。
- **本项目没有 `--card` 令牌**：`var(--card)` 会静默解析失败 → 背景全透明（浮层透出下层文字）。浮层底色一律 `var(--surface)` 并带 fallback。同类：`var(--shadow-strong)` 也未定义（`.mobile-more-menu` 约行 1847 引用，阴影不生效；10-02 发现未改）。
- 圆角：卡片/面板 8px、控件 7px、标签 5px。`body` 底另叠 32×32px 方格（≈`#eef4f3`）。品牌 `.logo-icon` = 深底圆角 8 + 右下 L 形青绿内阴影。
- 管理端 `src/admin-web` 是 **Element Plus 默认观感**（`#409eff` + `#001529` 侧栏），与用户端不是一套，别混用。

## 浏览器验收（agent-browser）

- 全局安装失败（`EPERM`），装到托管工作区：`WS="/c/Users/ming/.workbuddy/binaries/node/workspace"; cd "$WS" && npm install agent-browser --no-fund --no-audit && ./node_modules/.bin/agent-browser install`；调用 `"$WS/node_modules/.bin/agent-browser"`。
- 常用：`open/reload`、`snapshot -i`、`click eN`、`fill eN 值`、`set viewport 375 812`、`screenshot <绝对路径>`、`eval '<js>'`、`console --clear`、`errors`。
- 原生 `select`/`datetime-local` 在 snapshot 里常无名：用 `eval` 设 `value` 再 `dispatchEvent(new Event("input",{bubbles:true}))` 触发 v-model。**`fill` 写进 Vue 受控输入后可能被重置**（10-02 遇到）→ 这类链路改用后端用例 + 前端单测覆盖。
- 账号：用户端 `13800138000`/`Abc12345`，管理端 `admin`/`Admin12345`（另见 `启动.md`、`测试团队账号密码.md`）。登录页已不预填、无演示账号提示。
- 登录页「记住密码」仅在勾选且登录成功后写 localStorage（`dayliane_login_remembered`，base64 非加密），取消勾选即清除；密码框 `autocomplete="new-password"`、账号框与表单 `off`，别退回 `current-password`/`username`。
- 桌面端 `npm run dev` 只起 vite（1420），可在浏览器登录，但快捷时间轴取不到数据（依赖 Tauri 初始化）→ 桌面端列表/详情视觉验证需 Tauri 实机。

## 文档与协作偏好

- 计划文档在 `计划/`；已完成移到 `计划/已完成/`（归档前把头部状态与完成记录改成与实际一致）。
- 改动**最小化**：只改用户明确要求的部分；核对/结论放对话或 `D:\workbuddy\data`，不写进用户文档；同一文件**一次改完**。
- 根 `README.md` 是项目对外说明，「按现在的项目内容更新」属全量重写授权，但仍要逐项核源码/配置/计划，改完校验内链。
- `D:\workbuddy\data` 是交付物目录（含浏览器截图）。**截图少而精**：只截能一眼看出结论差异的（修复前/后、移动端 vs 桌面端），同一状态不连拍；能靠测试证明的不截图。

## 其他项目的成品与规范

- **开题报告 PPT**：源目录 `D://workbuddy//data//ktbg_ppt//开题报告//`（`slides/01..17.slide` 是源、`STORY.md` 是设计稿），**改 PPT 一律改 `.slide` 源**。改完跑 `D://workbuddy//data//ktbg_work//` 下的 `slidep-validate --all`、`check_overflow.py`、`check_bounds.py`、`verify_layers.py`（**语法校验查不出布局错**）。坑：**重跑 `slidep-start` 是「追加」不是「重建」**（17 页会变 34 页），干净重建＝`taskkill` 掉 `.slidep/pid` 的 node → 移走 pptx → 再 `slidep-start`。本机装了 PowerPoint，可 COM 导出单页 PNG 目视；页脚安全线 y=632。
- **毕业论文文献综述格式**（泉州师范学院）：**格式细节以原件与留档为准** —— 原件 `C://Users//ming//Downloads//材料3-文献综述封面与格式模板.doc`，提取留档 `D://workbuddy//data//文献综述格式要求-原件提取.txt`。论文《面向个体疲劳容量的日程排程系统设计与实现》，明经涛 231304011，指导教师**曾台盛 教授**（非副教授）。要点：A4、四边距 2.00cm；标题层级 `一、`(四号黑体) / `（一）`(小四黑体，左缩 2 字) / `1.`(五号黑体) / `（1）`(五号宋体)，正文五号宋体首行缩 2 字；**参考文献 ≥10 篇**、作者写到第三位其余「，等」、**按模板全角著录且不带 DOI**（图书示例被模板误标成 [C]，别照抄）。
