# Dayliane 日程提醒与任务协作系统

> 更新于 2026-12-30 · 数据库迁移 V53 · Windows 2.9.0

[毕设收尾总览与答辩顺序](./计划/收尾任务/毕设收尾总览.md) · [本地验收与恢复](./计划/收尾任务/服务器部署与数据保障使用与讲解指南.md)

Dayliane 是一个面向个人和小团队的日程规划、任务协作、疲劳评估与问题反馈系统，采用前后端分离的模块化单体架构。当前包含用户网页端、管理后台、Spring Boot 后端、Tauri 桌面端和 Capacitor 移动端五个交付物。

## 项目定位

- 管理个人日程、分组、日历、重复日程和提醒
- 为个人日程设置 1～5 级紧急程度与预计疲劳程度，并按时间、分组、紧急度或疲劳度查看
- 为跨天 / 长期日程记录每日进度（进度比例 + 当天疲劳），按天归集完成负荷
- 汇总每日计划/已完成负荷，通过日终调查逐步校准个人疲劳承受上限，并提供周 / 月回顾报告与 CSV 导出
- 个人日程可切换到「恢复精力」，在回顾页查看恢复记录、补记活动和对照个人自评。详见[恢复建模与统计规则](./计划/已完成/疲劳恢复建模计划.md)。
- 通过 iCal 订阅把个人日程接入外部日历客户端
- 创建团队并通过邀请码加入，创建、分配、接受、拒绝、完成和重新分配团队任务
- 普通成员创建的团队任务可进入“待管理员审批”状态，管理员批准后才正式安排
- 团队任务完成时记录执行人的完成疲劳程度，计入完成日动态疲劳，独立团队记录不参与个人模型学习
- 提供站内通知、提醒记录、浏览器通知和桌面原生通知
- 使用 AI 辅助解析自然语言日程、生成排程建议、拆解团队任务和优化任务描述
- 「问题反馈」工单模块：用户提交带截图的问题，公开大厅可见、可回复与关注，管理员统一处理并公开进展（默认关闭，由超级管理员开启）
- 通过管理后台维护系统资源、审计日志、管理员账号、AI Key 池与工单处理

## 当前功能状态

### 已具备

**账号与认证**

- 邮箱注册（邮箱验证码）、手机号登录、邮箱/手机号 + 密码登录、忘记密码重置
- Access Token + Refresh Token 登录、刷新、退出和禁用账号即时失效
- 登录页「记住密码」：用户主动勾选且登录成功后记住账号密码并回填，取消勾选立即清除
- 注册成功后回到登录页并自动填好邮箱与密码，由用户显式登录
- 邮箱注册总开关 `EMAIL_REGISTRATION_ENABLED`，可临时回滚为“停止新注册”

**个人日程**

[使用与讲解指南](./计划/收尾任务/个人日程管理系统使用与讲解指南.md)提供演示步骤、跨天规则、附件操作和跨端同步说明。

- 增删改查、持久化分组、日历、时区化今日/未来视图，以及紧急度和预计疲劳度字段
- 按时间、分组、紧急程度、疲劳程度四种模式查看，支持服务端分区统计和稳定排序
- 重复日程（rrule）、单次例外调整与整个序列的批量操作
- 每日进度记录（进度百分比 + 当天疲劳），进度可回退与修正，进度与完成状态可互相还原
- 完成、取消、恢复、手动排序（含已完成分组排序）与逾期置顶
- iCal 订阅令牌、订阅帮助页与导出
- 个人日程支持附件、图片、执行清单与私人笔记，同一账号可同步执行记录并处理冲突。跨天持续任务显示在实际占用的日期，恰好结束于零点时不占用新的一天。

**疲劳与负荷**

- [疲劳度系统使用与讲解指南](./计划/收尾任务/疲劳度系统使用与讲解指南.md)涵盖三端入口、自评、动态疲劳、精力恢复、演示步骤和验收范围。
- 每日计划负荷、已完成负荷、个性化承受上限、创建前负荷试算、分级提醒和“今天不再提醒”
- 日终 0～100 疲劳调查、昨日补填、稍后提醒、跳过、异常因素
- 基于有效调查逐步校准个人承受上限和五档疲劳系数，支持锁定、重置、历史删除和数据保留期限
- 周 / 月疲劳与负荷回顾报告和 CSV 导出

**团队协作**

- 团队成员角色和权限：`owner > admin > member`
- 团队任务审批、接受/拒绝、完成、重分配、取消/恢复和操作时间轴
- 团队任务完成疲劳按执行人记录，计入完成日动态疲劳

**通知与提醒**

- 日程与团队任务提醒、提醒历史、通知偏好和站内通知
- 通知类型：日程提醒、任务分配、任务状态、成员加入、任务审批、审批通过/未通过、任务待补位、计划疲劳提醒、实际疲劳提醒、疲劳调查、工单通知（提交确认、管理员回复、状态变更、置顶与合并）
- 浏览器通知与桌面原生通知

**AI**

- [AI 助手](./计划/Dayliane产品优化与跨端演进计划.md)支持今日规划、剩余时间重排、逾期处理、自然语言批量改期、疲劳感知和日 / 周复盘。用户端首页与桌面快捷时间轴可进入。最近一次调整在同一后端进程中最长 30 分钟可撤销。
- 「AI 规划并预览」请求现有模型排序，再由后端校验空档。选择「本地排程」不调用模型。两周分析可按日期查看负荷和待办。模型不可用时显示错误和系统统计。
- 自然语言日程解析、排程建议、团队任务拆解、今日建议和任务描述优化
- 隐私化调用日志；管理端多 Key 配置池（启用/停用、优先级、独立 Base URL、连通性测试），调用失败按优先级切换后备 Key，环境变量 Key 作为兜底

**工单（问题反馈）**

- 用户端公开大厅：搜索（防抖 + 请求序列保护）、分类/模块/状态筛选、全部/我的提交/我的关注视图、置顶优先和分页
- 提交表单：相似工单查重提示、截图上传（进度/重试/移除）、公开范围提示和离开确认
- 详情页：原文、解决摘要与修复版本、讨论分页、处理时间线、截图灯箱、关注、「我也遇到」、确认解决、撤回和重新处理
- 管理端：认领/转交处理人、优先级、置顶、隐藏与恢复、状态变更（带原因与解决摘要）、公开回复与内部备注隔离、重复工单合并与取消合并（可撤销，禁止循环与嵌套）、操作日志
- 模块开关：数据库单行配置，默认关闭，超级管理员在管理端切换；后端每次请求校验，关闭时用户端工单接口返回 503 `TICKET_FEATURE_DISABLED`，工单通知同步对用户隐藏
- 附件：随机存储键、扩展名 + 魔数 + 解码三重校验、40MP 上限、临时附件 24 小时未绑定自动清理、读取必须带鉴权

**管理后台**

- 用户、团队、日程、团队任务、通知、提醒记录、管理员账号的资源列表与详情
- 统计概览、操作审计日志、超级管理员权限控制
- AI 配置（Key 池、服务商参数）与 AI 调用日志、用量统计
- 工单管理与模块开关

**桌面端（Tauri 2）**

- 完整工作台通过 `@web` 复用用户端页面：四视图、负荷摘要、日终调查、工单、通知等
- 快捷时间轴小窗（同一主窗口的 `quickTimeline` 模式）与快捷日程/任务/团队任务编辑器
- 快捷团队任务拆解、快捷疲劳调查、快捷提醒选择
- 系统托盘与托盘菜单跳转、未填调查提醒、窗口置顶、透明度调节和原生通知
- 桌面偏好设置与自定义标题栏

**移动端（Capacitor 7）**

- `src/mobile` 以 `@web` 复用用户端类型、API 与 store，页面按单手操作重排：登录注册、忘记密码、首页、日程与月历、团队任务、通知、疲劳、工单、日历订阅等 24 条路由
- Access Token 仅内存持有，Refresh Token 存原生 Preferences；并发请求单飞刷新，页面不直接操作 localStorage
- 推送：客户端已接入 APNs / FCM token，并登记到后端 `POST /api/v1/push/devices`（V34）；FCM / APNs 服务端实际投递尚未接入
- 深链接 `dayline://` 与前后台生命周期已接入；iOS 工程需在 macOS 生成（Android 返回键适配仍在计划中）

### 社区与计划库

- 从[社区](http://127.0.0.1:5173/community)进入「我的收藏」整理收藏夹，或点击作者头像进入主页发私信。在[我的私信](http://127.0.0.1:5173/community?dm=all)查看和回复。详见[收藏与私信双账号演示](./计划/收尾任务/社区系统使用与讲解指南.md#收藏与私信双账号演示)。
- [团队招募](http://127.0.0.1:5173/community?recruit=discover)支持所有者与管理员发布、非成员申请、审批入队和互动通知。可按[双账号演示步骤](./计划/收尾任务/社区系统使用与讲解指南.md#团队招募双账号演示)验证。
- [我的社区主页](http://127.0.0.1:5173/community?profile=me)可查看获赞和被收藏统计，在「编辑主页」选择是否公开挑战进度与徽章。[互动消息](http://127.0.0.1:5173/community?inbox=1)集中查看点赞、关注、评论和回复，与站内通知共用已读状态。
- [挑战中心](http://127.0.0.1:5173/community?challenge=all)提供七个内置挑战。加入后可以手动打卡或单独确认导入个人日程。用[今天先做一件事](http://127.0.0.1:5173/community?challenge=7)即可当天演示获得徽章，分享进度时私人心得不会写入草稿。
- [使用与演示步骤](./计划/收尾任务/社区系统使用与讲解指南.md#毕设演示顺序)涵盖浏览、关注、话题、问答采纳、复盘、多图与从本人日程生成分享计划。
- 社区开启后，本地开发环境的计划库提供 20 份独立示例。可自选事项、调整时间、查看冲突与负荷，再确认导入。示例开关为 `app.community-examples`，默认仅开发和测试启用。

### 猫猫陪伴

- 2.5.0 增加性格、成长阶段和陪伴月历。完整的专注、休息轮次按结束时间写入个人日记，不上报专注任务标题。五档动作、成长规则和演示步骤见[猫猫陪伴系统使用与讲解指南](./计划/收尾任务/猫猫陪伴系统使用与讲解指南.md)。保存纪念卡可下载 PNG，写社区草稿只会生成本机统计草稿。
- 右键猫猫展开菜单，悬停后可拖动。桌面偏好可设置缩放、全屏自动隐藏、鼠标穿透和自主散步，穿透后也可从这里恢复。临时隐藏支持 15、30、60 分钟和本机当日剩余时间。

- 登录后从 Web 首页、移动首页或桌面快捷时间轴打开「猫猫小屋」。装扮可改名、换毛色和配饰。每天第一次摸猫记一次，累计 3 天解锁小雏菊，7 天解锁皇冠，间断不清零。打开小屋时会重新读取账号进度。
- 桌面端在「桌面偏好 → 桌面猫猫」开启悬浮窗。拖动左下角圆点可移动，右下角展开菜单。支持专注、休息、查看下一项、打开助手、暂时隐藏或关闭。仅普通个人日程可二次确认完成。团队关联和进度跟踪日程仍从详情处理。
- 「听听 AI 猫猫」和「AI 悄悄话」仅点击时调用现有模型，需开启个人 AI 数据记录，计入已有额度。发送时刻、陪伴天数、待办数和可用的负荷、休息及自评分档，排除日程名称、正文和附件。
- 环境设置可减少动画。天气默认关闭，手动搜索时将城市名发送到 [Open-Meteo 城市搜索](https://open-meteo.com/en/docs/geocoding-api)，选定城市后通过[天气接口](https://open-meteo.com/en/docs)查询城市坐标对应的天气。城市只保存在本机，随时可以清除，不使用 GPS。

### 当前交付边界

- 独立团队任务按执行人计入完成日动态疲劳，不参与个人容量校准。已关联个人日程的同一份工作只计一次。
- 疲劳结果只用于个人日程规划参考，不构成医疗诊断或健康建议。
- 日程可填写预计投入时间。实际投入时间的完整核对和跨多天负荷精确分摊仍待增强。
- 工单模块默认关闭；截图存放于后端本地目录（`DAYLIANE_TICKET_STORAGE_DIR`，本机默认 `./data/tickets`，Compose 为 `/app/data/tickets` 并挂载宿主机 `./data/tickets`），备份或迁移时需连同该目录一起带走。
- 工单限流、登录失败限流和邮箱敏感操作限流都保存在**单个后端进程内存**中，多实例部署需要在可信网关补同等限流，或改用共享的分布式计数存储。
- 根目录 `Dayliane-timeline.exe` 已更新至 2.9.0。本地安装包与旧版备份位于 `releases/desktop/2.9.0/20261230-032654/`。切换前保存编辑内容并从系统托盘退出旧实例。详见[打包与验收记录](./计划/收尾任务/Windows桌面端使用与讲解指南.md)。
- 移动端已交付 M1 主体页面（`src/mobile`）：登录/注册/改密、首页、日程、团队任务、通知、疲劳、工单、日历订阅；推送目前只完成设备登记，FCM / APNs 实际投递尚未接入；iOS 工程需在 macOS 生成。
- 服务器现状本轮未联网核实。已完成本地数据库和工单图片恢复，域名与 HTTPS、异地自动备份和服务器重启恢复仍需单独验收。

业务边界、接口、算法与验收记录见：

- [个人日程紧急度与疲劳评估实现记录](./计划/已完成/个人日程紧急度与疲劳评估实现计划.md)
- [用户端计划 v2.1-2：疲劳模型与团队完成负荷收敛版](./计划/已完成/用户端计划v2.1-2.md)
- [用户端疲劳度每日进度修复](./计划/已完成/用户端疲劳度每日进度修复.md)
- [工单模块开发计划](./计划/已完成/工单模块开发.md)
- [用户邮箱注册与认证改造计划](./计划/已完成/用户邮箱注册与认证改造计划.md)

## 技术架构

```text
 web-user :5173 ───────┐
 admin-web :5174 ──────┤
 desktop / Tauri 2 ────┼── HTTP / JSON ──> Spring Boot API :8080 ──> MySQL 8.4
 mobile / Capacitor 7 ─┘                         └─────────────> AI Provider
```

技术栈：

- 后端：Java 17、Spring Boot 3.4.5、Spring JDBC、Flyway、MySQL 8.4
- 用户端：Vue 3、Vite、Vue Router、Pinia、lucide 图标、Vitest
- 管理后台：Vue 3、Vite、Element Plus、Pinia、Vitest
- 桌面端：Tauri 2、Vue 3、TypeScript、Vite、Rust/Cargo
- 移动端：Capacitor 7、Vue 3、TypeScript、Vite、Pinia、Vitest
- AI：由后端统一调用，支持管理端维护的加密 Key 池和环境变量兜底
- 工单截图：后端本地目录存储，读取必须带鉴权，不做永久公开地址

## 目录结构

```text
.
├─ .github/workflows/ci.yml   CI：后端测试、用户端与管理端测试/类型检查/构建、Compose 校验与镜像构建（桌面端与移动端未纳入 CI）
├─ .env.docker.example        Docker 环境变量模板
├─ README.md
├─ docker-compose.yml
├─ deploy/                    SPA 容器内的 Nginx 配置
├─ design/                    架构、数据库与 API 设计文档
├─ ops/                       管理端运维采集脚本与 systemd 示例
├─ 计划/
│  ├─ 后续计划.md
│  ├─ Dayliane产品优化与跨端演进计划.md
│  ├─ 桌面端计划v2.2.1.md
│  ├─ 移动端App开发计划.md
│  ├─ 移动端接口联调文档.md
│  ├─ 收尾任务/                功能使用、演示与验收记录
│  └─ 已完成/                  已交付的开发计划与社区模板候选快照
├─ logs/                      运行时日志和调试输出
└─ src/
   ├─ backend/                Spring Boot 后端
   ├─ web-user/               Vue 用户网页端
   ├─ admin-web/              Vue 管理后台
   ├─ desktop/               Tauri 桌面端（Rust 层位于 src/desktop/src-tauri）
   └─ mobile/                Capacitor 移动端（android/ 工程已生成）
```

完整桌面工作台通过 `@web` 复用用户端页面；快捷小窗口是同一主窗口的 `quickTimeline` 模式，不是独立的第二个窗口。

## 数据库与迁移

- Flyway 在 dev 与 prod 都启用，**重启后端即自动应用迁移**；测试 profile 关闭 Flyway，改用 `src/test/resources/schema-test.sql`。
- 迁移脚本只增不改：已执行过的版本不得修改，新变更追加新的版本号。
- 当前最高版本 **V53**。V46 为跨端执行记录，V47 为动态疲劳，V48 至 V53 为社区扩展。V35 至 V36 支持团队任务关联和时间类型，V37 至 V41 支持社区及审核，V42 支持日程附件，V43 支持恢复日程和手动补记，V44 按账号保存猫猫装扮与累计陪伴天数，V45 增加性格、小屋与日记事件。
- V30 增加管理端数据视图、系统状态、AI 配额和安全遥测基础表；V31 增加风险复核、AI 配额覆盖规则与告警分类；V32 增加疲劳时长快照与冷启动先验；V33 增加团队模块开关（`team_setting`）；V34 增加移动端推送设备登记表（`push_device`）。工单模块仍由 V29 提供 8 张表（`ticket_setting`、`ticket`、`ticket_message`、`ticket_attachment`、`ticket_follow`、`ticket_reaction`、`ticket_event`、`ticket_idempotency`）。
- 真实 MySQL 迁移路径测试需要环境变量 `DAYLIANE_TEST_MYSQL_URL` / `DAYLIANE_TEST_MYSQL_USERNAME` / `DAYLIANE_TEST_MYSQL_PASSWORD`，未提供时相关用例会被跳过。
- 演示/种子账号（V2、V4、V6）在生产配置下已由 V11 改写为 BCrypt 哈希并置为停用；开发环境由 `DEMO_DATA_ENABLED` 重新初始化本地演示数据。
- 数据库名称统一使用 `dayline`；`dayliane` 仅保留为产品标识、Java 包名和历史目录名。

## 配置与安全

AI 调用统一经过后端，前端不会保存或暴露明文 AI Key。

### 环境变量

`src/backend/application-example.env` 提供后端基础变量模板，`.env.docker.example` 提供 Docker 模板。Spring Boot 不会自动读取前者，请通过终端、IDE 或部署环境显式注入（仓库不再附带自动加载 `.env` 的启动脚本，写法见「本地开发」）。主要变量如下：

```text
SPRING_PROFILES_ACTIVE
DEMO_DATA_ENABLED
SERVER_PORT
DB_HOST
DB_PORT
DB_NAME
DB_USERNAME
DB_PASSWORD
JWT_SECRET
TRUST_FORWARDED_HEADERS            # 是否信任代理转发的客户端 IP，默认 false
EMAIL_REGISTRATION_ENABLED         # 新邮箱注册总开关，默认 true；临时回滚时设为 false
EMAIL_OTP_SECRET                   # 邮箱验证码摘要密钥，生产环境使用独立随机值
EMAIL_OTP_TTL                      # 验证码有效期，默认 5m
EMAIL_OTP_RESEND_COOLDOWN          # 同邮箱重发冷却，默认 60s
EMAIL_OTP_MAX_ATTEMPTS             # 单个验证码最大尝试次数，默认 5
EMAIL_OTP_MAX_PER_EMAIL_PER_DAY    # 同邮箱每日发送上限，默认 10
EMAIL_OTP_MAX_PER_IP_PER_HOUR      # 同 IP 每小时发送上限，默认 30
TENCENT_SES_ENABLED                # 腾讯云邮件发送开关，默认 false
TENCENT_SES_REGION
TENCENT_SES_SECRET_ID
TENCENT_SES_SECRET_KEY
TENCENT_SES_FROM_EMAIL
TENCENT_SES_TEMPLATE_ID
TENCENT_SES_REPLY_TO
REMINDER_SCAN_TOKEN
AI_ENABLED
AI_PROVIDER
AI_MODEL
AI_API_BASE_URL
AI_API_KEY                 # 环境变量兜底 Key
AI_API_KEY_ENCRYPTION_SECRET
AI_ALLOWED_HOSTS
AI_REQUEST_TIMEOUT
AI_TOTAL_TIMEOUT
DAYLIANE_TICKET_STORAGE_DIR        # 工单截图存储目录，默认 ./data/tickets；生产必须挂宿主机卷
DAYLIANE_TICKET_MAX_FILE_SIZE      # 工单单文件上限，默认 11MB（业务校验为 10MiB）
DAYLIANE_TICKET_MAX_REQUEST_SIZE   # 工单单请求上限，默认 13MB
DAYLIANE_FATIGUE_ENABLED          # 疲劳模块总开关，默认 true
DAYLIANE_FATIGUE_ALERTS_ENABLED   # 负荷提醒开关，默认 true
DAYLIANE_FATIGUE_SURVEYS_ENABLED  # 日终调查开关，默认 true
DAYLIANE_FATIGUE_LEARNING_ENABLED # 个性化校准开关，默认 true
DAYLIANE_FATIGUE_RETENTION_DAYS   # 调查数据保留天数，默认 180
DAYLIANE_FATIGUE_ALLOWED_USER_IDS # 可选灰度用户 ID 列表；留空表示不限制
```

`TRUST_FORWARDED_HEADERS` 只能在后端端口不对公网开放、且仅允许可信反向代理直连时设为 `true`，并由该代理覆盖客户端传入的 `X-Forwarded-For`。Docker Compose 默认将后端 `8080` 端口映射到宿主机，因此模板保持 `false`，避免客户端伪造来源 IP 绕过验证码和登录限流。

`EMAIL_REGISTRATION_ENABLED=false` 是新邮箱注册的临时回滚开关：会同时停止注册验证码发送和公开邮箱注册，并返回 HTTP 503 `registration unavailable`；既有邮箱/手机号登录、绑定邮箱和找回密码不受影响。内部兼容用的手机号注册服务方法不受此开关影响。

工单的限流阈值（建单 2 次/分、20 次/天，回复 10 次/分、100 次/天，上传 200MB/天，读取 120 次/分）与图片像素上限（4000 万像素）目前写在 `application.yml`，不是环境变量，需要调整时直接改配置。

公开部署前请确认：演示账号已在 V11 中停用、`DEMO_DATA_ENABLED=false`、`JWT_SECRET` 与 `EMAIL_OTP_SECRET` 为独立随机值、`TRUST_FORWARDED_HEADERS` 保持 `false`（或已由可信代理覆盖来源 IP）。历史上使用过的密钥即使已从仓库或配置文件移除，也应在服务商控制台完成轮换后再部署生产环境；`AI_API_KEY_ENCRYPTION_SECRET` 在已有加密数据的环境中必须保持稳定。

### 管理端 Key 池

管理员可以在管理端的 AI 配置页面直接维护多个 Key：

1. 按优先级从前到后尝试启用的 Key。
2. 当前 Key 调用失败后自动尝试后面的 Key。
3. 每个数据库 Key 可选配置独立 Base URL；留空时继承服务商配置中的默认地址。
4. Base URL 会自动补全 `/v1`；传入完整的 `/v1/chat/completions` 地址时会规范化为 Base URL。
5. 数据库中只保存加密密文和脱敏值，页面不回显明文。
6. 环境变量 `AI_API_KEY` 作为最后兜底，不参与数据库 Key 的优先级排序。
7. Key 的启用状态、优先级调整、测试结果和变更操作写入审计日志。

独立 Key 地址仅允许 HTTPS 且必须解析到公网地址；默认/环境变量地址仍受 `AI_ALLOWED_HOSTS` 限制。

### 限流与并发约定

- 登录失败限流、邮箱敏感操作的当前密码校验限流、工单提交/回复/上传限流都保存在单个后端进程内存中，适用于当前的单实例部署。
- 管理端修改工单状态、优先级、隐藏等操作使用乐观版本号，版本不一致返回冲突，由管理端提示刷新后重试。

## 本地开发

Windows 下，准备好本地数据库、JDK 17 和 Node.js 后，双击根目录的 [一键启动.bat](./一键启动.bat)。脚本会检查 MySQL，启动后端、用户端、管理端和移动端预览，全部就绪后自动打开三个前端页面。再次运行会复用已就绪的服务。

如需只启动服务，在 PowerShell 中执行 `.\一键启动.bat -NoBrowser`。启动日志保存在根目录的 `logs` 文件夹。

以下相对路径命令均假定当前目录为仓库根目录。

### 前置条件

- JDK 17
- Node.js 与 npm
- MySQL 8.0+，或使用 Docker Compose 启动 MySQL
- 开发桌面端或打包桌面端时，需要 Rust/Cargo 和 Tauri 所需的 Windows 构建工具

### 启动后端

```powershell
cd .\src\backend
.\mvnw.cmd spring-boot:run
```

默认地址：`http://localhost:8080`

仓库不再提供 `start-backend-java17.cmd`。如果本机 `JAVA_HOME` 不是 JDK 17（例如指向 JDK 8），请先在当前终端切换，否则编译会在文本块和 `switch` 表达式上报语法错误：

```powershell
$env:JAVA_HOME = 'D:\JDK(java)'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
```

Spring Boot 不会自动读取根目录 `.env`，需要先在终端注入其中的变量（如 `DB_PASSWORD`、`JWT_SECRET`、`EMAIL_OTP_SECRET`）再启动。

### 启动用户网页端

```powershell
cd .\src\web-user
npm install
npm run dev
```

默认地址：`http://localhost:5173`

### 启动管理后台

```powershell
cd .\src\admin-web
npm install
npm run dev
```

默认地址：`http://localhost:5174`

### 启动桌面端

桌面端开发配置位于 `src/desktop`：

```powershell
cd .\src\desktop
npm install
npm run tauri:dev
```

如只需在浏览器中预览桌面布局：

```powershell
npm run dev -- --port 1420
```

Tauri 窗口默认尺寸为 `1280 × 800`，完整工作台最小尺寸约为 `1024 × 680`；快捷时间轴约为 `468 × 760`，最小约为 `420 × 600`。

### 启动移动端（浏览器预览）

日常查看和验收移动端 UI 统一使用[浏览器手机预览](http://127.0.0.1:5175/preview.html)。先启动本地后端并确认[健康检查](http://127.0.0.1:8080/actuator/health)返回 `UP`。从项目根目录执行以下命令。移动端复用 `@web` 模块，首次运行或依赖变化时需安装两个前端的依赖。

```powershell
npm --prefix .\src\web-user install
npm --prefix .\src\mobile install
node .\ops\mobile-preview.mjs
```

后续只需运行最后一行，保持窗口运行。预览脚本固定使用本机 `5175`，管理端继续使用 `5174`。打开[手机尺寸预览](http://127.0.0.1:5175/preview.html)登录，可切换尺寸和页面。默认 390 × 844，也可打开[无外框移动端](http://127.0.0.1:5175/)。浏览器会话与网页用户端独立，数据共用本地后端。停止时按 `Ctrl+C`。

真机 / 模拟器调试需先 `npm run build`，再 `npx cap sync android` 后用 Android Studio 打开 `src/mobile/android`；模拟器访问宿主机后端要把 `VITE_API_BASE_URL` 改成 `http://10.0.2.2:8080/api/v1`。

### 工单模块本地调试

- 模块默认关闭：用超级管理员登录管理端「工单管理」开启，或直接改 `ticket_setting` 表的 `enabled` 字段。
- 截图落盘目录默认 `src/backend/data/tickets`（相对启动目录），本地调试可直接查看。
- 上传上限依赖 `spring.servlet.multipart` 配置（11MB / 13MB），默认值已配置在 `application.yml`。

## 自动化检查

```powershell
# 后端（带 MySQL 环境变量时会额外跑真实迁移路径用例）
cd .\src\backend
.\mvnw.cmd test

# 用户端
cd ..\web-user
npm test
npm run typecheck
npm run build

# 管理端
cd ..\admin-web
npm test
npm run build

# 桌面端
cd ..\desktop
npm test
npm run typecheck
npm run build
npm run tauri:build

# 桌面端 Rust 层
cd .\src-tauri
cargo check
cargo test

# 移动端
cd ..\..\mobile
npm test
npm run typecheck
npm run build
```

本地一键打包请使用根目录的 `一键打包桌面端.bat`，会在测试、构建和校验通过后备份并替换根目录程序。若只想构建，请在桌面端目录运行 `npm run tauri:build`。详见[产品优化与跨端演进计划](计划/Dayliane产品优化与跨端演进计划.md)。

最近一次全量回归基线（2026-10-24）：

| 目标 | 结果 |
| --- | --- |
| 后端 `mvn test`（H2 测试 schema；未配置真实 MySQL 时迁移路径用例跳过） | 264 项，263 通过，1 跳过 |
| 用户端 | 77 项通过 |
| 管理端 | 55 项通过 |
| 桌面端 | 32 项通过 |
| 移动端 | 26 项通过，`typecheck` 无报错 |

## Docker 部署

在项目根目录准备 Docker 环境变量文件，至少设置数据库密码、JWT 密钥、邮箱验证码摘要密钥和内部提醒扫描密钥，然后运行：

```powershell
Copy-Item .env.docker.example .env
# 编辑 .env，至少替换 DB_PASSWORD、JWT_SECRET、EMAIL_OTP_SECRET 和 REMINDER_SCAN_TOKEN
docker compose up --build -d
```

默认数据库名为 `dayline`，与 `docker-compose.yml`、后端示例环境变量保持一致。

启动后访问：

- 用户端：`http://127.0.0.1:5173`
- 管理端：`http://127.0.0.1:5174`
- 后端健康检查：`http://127.0.0.1:8080/actuator/health`

Docker Compose 当前负责后端、MySQL、用户端和管理端；桌面端与移动端需要在客户端单独构建和运行。内部提醒扫描接口必须携带 `X-Internal-Token`，值为部署环境中的 `REMINDER_SCAN_TOKEN`。

### 工单模块部署（已在仓库内配置）

1. **截图持久化**：`docker-compose.yml` 已把宿主机 `./data/tickets` 挂载到后端 `/app/data/tickets`，并透传 `DAYLIANE_TICKET_STORAGE_DIR=/app/data/tickets`。首次启动前确认宿主机目录可写；备份或迁移服务器时要把该目录一起带走，否则重建容器后截图丢失。
2. **Nginx 上传上限**：`deploy/spa-nginx.conf` 已在 `location /api/` 设置 `client_max_body_size 13m;`，与后端 11MB 单文件上限匹配。更新配置后需要重建 `web-user` 镜像（`docker compose up -d --build web-user`）才会生效。

> 推送设备登记表 `push_device` 由 V34 在后续启动时自动创建；Compose 不需要额外配置。FCM / APNs 实际投递仍未接入。

六个 `DAYLIANE_FATIGUE_*` 变量当前未由 `docker-compose.yml` 显式透传，容器部署默认使用上方标注的默认值；如需覆盖，应将对应变量加入后端服务的 `environment` 配置。腾讯云 SES 默认关闭，启用前必须完成发信域名、发信地址和模板审核，并通过环境变量注入凭证，不能把密钥提交到仓库。

用户端、管理端、桌面端和移动端的 API 地址分别参考各目录下的 `.env.example`（移动端为 `.env.development` / `.env.production`），默认后端地址为 `http://localhost:8080/api/v1`（桌面端与移动端默认使用 `127.0.0.1`）。

## 相关文档

- [13 个模块的使用指南、演示顺序与测试结果](./计划/收尾任务/毕设收尾总览.md)
- [团队任务关联计划归档](./计划/已完成/团队任务加入个人日程计划.md) · [AI 助手计划归档](./计划/已完成/AI助手与智能排程计划.md)

- [个人日程管理系统使用与讲解指南](./计划/收尾任务/个人日程管理系统使用与讲解指南.md) · [个人日程交付归档](./计划/已完成/个人日程管理系统开发计划.md)

- [猫猫陪伴系统使用与讲解指南](./计划/收尾任务/猫猫陪伴系统使用与讲解指南.md) · [两期开发记录](./计划/已完成/猫猫陪伴系统开发计划.md)

- [社区系统使用与讲解指南](./计划/收尾任务/社区系统使用与讲解指南.md) · [社区开发计划归档](./计划/已完成/社区功能开发计划.md) · [后续事项](./计划/Dayliane产品优化与跨端演进计划.md#社区后续事项)

- [当前产品优化与跨端演进计划](./计划/Dayliane产品优化与跨端演进计划.md)
- [MVP 总体计划（归档）](./计划/已完成/日程提醒App计划文档.md)
- [后续计划（公开部署前门禁）](./计划/后续计划.md)
- [工单模块开发计划](./计划/已完成/工单模块开发.md)
- [桌面端计划 v2.2.1](./计划/桌面端计划v2.2.1.md)
- [管理端计划 v2.3.1](./计划/已完成/管理端计划v2.3.1.md)
- [移动端 App 开发计划](./计划/移动端App开发计划.md)
- [移动端 UI 重建计划（归档，含首页疲劳猫猫）](./计划/已完成/移动端UI重建计划.md)
- [移动端接口联调文档](./计划/移动端接口联调文档.md)
- [疲劳计量优化与冷启动修复计划](./计划/已完成/疲劳计量优化与冷启动修复计划.md)
- [疲劳计量模式评估与演进计划](./计划/已完成/疲劳计量模式评估与演进计划.md)
- [运维采集说明](./ops/README.md)
- 已完成计划归档：[计划/已完成](./计划/已完成)

## 后续规划

1. 在独立环境检查 Docker Compose 全栈与 MySQL 8.4、存量时间语义和异地备份恢复，按[部署门禁](./计划/后续计划.md)逐项验收。
2. 在 Windows 原生环境验证缩放、快捷键、托盘、安装、升级和回滚，完成签名与更新方案。
3. 移动端继续接入 FCM / APNs 服务端投递，完成真机、离线恢复与发布签名验收。
4. 在获准的测试环境核对邮件送达、模型输出与额度，接入真实运维采集。
5. 其他功能候选和分端验收保留在[跨端演进计划](./计划/Dayliane产品优化与跨端演进计划.md)。
