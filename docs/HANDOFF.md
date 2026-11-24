# 轻课北理工版开发交接

更新于 2026-11-24（北京时间）。当前交付为 **轻课 1.7.0**。下一步优先在 vivo X300 Ultra（Android 16）上验收覆盖安装、北理工课表同步和三种消息来源，再处理实际发现的问题。

## 当前交付

| 项目 | 当前状态 |
| --- | --- |
| 手机安装包 | [Qingke-1.7.0.apk](../dist/Qingke-1.7.0.apk)，204,397,272 字节，ARM64，正式签名 |
| 应用标识 | `com.lzx21.schedule`，`versionCode 26`，Room 数据库版本 8 |
| 安装方式 | 覆盖现有轻课。旧版课程、个人日程和识别草稿通过迁移保留 |
| 开发目录 | `C:\Users\lzx21\Documents\schedule`。本次在该目录未检测到 Git 仓库，交接以本地文件和已签名 APK 为基准 |

安装包 SHA-256 已与发布记录核对一致。

```text
3fdcca76006f2e62c864608247f3f6e8f52031d92a5cada5839148851ca3b4a4
```

天津大学版「天王老子」是独立应用，包名为 `com.lzx21.schedule.tju`。它与轻课共用部分日程和消息代码，各有自己的学校登录、应用数据和通知授权。天津大学版的交付与维护见 [天大版记录](TJU-LITE.md)。

## 三条主要流程

- **课表同步。** 应用用内置 GeckoView 打开北理工官方页面。有会话时直接继续，过期后可用手机上保存的登录信息通过原网页尝试一次。学校要求验证码时转入可见页面，由用户完成验证。内置脚本读取主课表的网页表格文字，随后在本地解析周次、星期、节次和地点。进度按阶段显示，保存后显示成功，采集或校验失败时保留旧课表。未排课及调课侧栏在当前读取范围之外。[浏览器选型和验证记录](research/BROWSER-ENGINE-2026-11-17.md)
- **日程与提醒。** 首页空白时段可快捷新建，日程页可以查看今天、本周、截止待办。开始时间用日期选择器和时分滚轮调整。每天、工作日、每周、每月重复均设总次数，编辑和删除作用于整个系列。课程默认提前 30 分钟、日程提前 10 分钟。提醒触发时若有另一门课或日程进行中，发送静音通知。空闲时按设置响铃，可用本地音频。待办的截止日期与日程的开始时间分别保存。[需求说明](REQUIREMENTS.md)
- **消息收件箱。** 用户授权并开启来源后，应用从微信、QQ、钉钉的新通知接收可见正文，先在本地筛选和去重。自动 AI 识别默认关闭。用户可逐条发送候选，或开启自动识别后将筛中的正文交给 DeepSeek。生成结果默认核对后加入，可改后保存。自动加入需单独开启，仅接受有明确日期和起止时间、经原文对照且无冲突的事项。漏读可粘贴或通过安卓分享文字补录。通知未显示正文或消息已成为历史时，自动读取无法取得完整原文。[收件箱说明](features/BIT-MESSAGE-INBOX.md)

## 代码入口

| 改动范围 | 建议先看的文件或目录 |
| --- | --- |
| 北理工首页、学校同步、依赖装配 | `app/src/bit/java/com/lzx21/schedule/` 内的 `MainActivity.kt`、`ScheduleApplication.kt`、`platform/importer/`、`platform/refresh/` |
| 浏览器和网页采集脚本 | `school-browser/`。先改该模块的源脚本，再构建验证打包后的扩展 |
| 通知监听、筛选、收件箱 | `tju-app/src/main/java/com/lzx21/schedule/messages/`。北理工版通过 `app/build.gradle.kts` 直接编译这份代码。`TjuMessageInboxActivity` 的类名是历史命名，两版共用 |
| 今天、本周、截止待办界面 | `tju-app/src/main/java/com/lzx21/schedule/ui/agenda/`，两版共用 |
| 日程、草稿、待办、提醒与迁移 | `app/src/main/java/com/lzx21/schedule/` 下的 `domain/`、`data/`、`platform/reminder/`，数据库入口为 `TimetableDatabase.kt` |

修改共用业务逻辑时同时检查 `:app` 和 `:tju-app`。学校登录及课表采集改动先明确是哪一版。数据库升级补充迁移，保留已有数据。学校账号、API 密钥及发布签名材料通过各自的本地配置保管，交接时仅传递源码、文档和需分发的安装包。[完整架构](../ARCHITECTURE.md)

## 构建与发布

从项目根目录使用 PowerShell 7.2 或更高版本。现有 Windows 环境使用 Android Studio 自带 JBR，SDK 位于 `android-sdk/`，Gradle 缓存位于 `.gradle-user-home/`。正式包由 `tools/build-release.ps1` 构建和签名，它会检查签名升级链和 APK 完整性。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$env:JAVA_TOOL_OPTIONS = '-Duser.home=C:\Users\lzx21'
$env:GRADLE_USER_HOME = Join-Path (Get-Location) '.gradle-user-home'
.\gradlew.bat --offline --console=plain :app:testReleaseUnitTest :app:lintRelease
.\tools\build-release.ps1 -Offline
```

正式更新递增 `versionCode` 并沿用既有签名。受限环境下若测试缓存拒绝访问，先核对用户目录和运行权限。模拟器使用 `tools/start-emulator.ps1` 启动 `emulator-5562`，通过 `-PqingkeEmulator=true` 构建 x86_64 实验包。实验包仅供模拟器使用，手机交付取 `dist/` 下的正式包。[发布与签名](RELEASE.md) · [模拟器配置与诊断](EMULATOR-DEBUGGING.md)

## 验收顺序

1. **覆盖安装与学校同步。** 确认旧课表、日程、草稿仍可见。点「同步」，分别观察已有会话与需要重新登录时的进度、验证码交互、入库和成功提示。失败时记录版本、停留百分比和提示文字。此前 1.5.1 在模拟器上成功读取真实课表并在同一会话再次后台同步，1.7.0 的 vivo 登录与读取待复核。
2. **三款真实应用的通知。** 在「收件箱 → 识别设置」授予通知使用权，按需选择来源并在手机填写 DeepSeek 密钥。先保持自动加入关闭，分别发送一条普通通知、一条有明确时间的安排，检查哪些进入收件箱。再确认基准日期、改后保存和冲突待核对。补测折叠通知、锁屏期间收到通知，以及文字分享补录。
3. **日程提醒。** 先做锁屏试响，再分别设一条空闲时触发和一条与现有课程或日程重叠的提醒。核对响铃、手动停止、静音通知及系统重启后的提醒恢复。

1.7.0 发布时共执行 282 项自动检查，修正迁移测试配置后复测 6 项，最终通过。Lint 为 0 错误、16 项提示。Android 16 模拟器完成从 1.6.0 覆盖升级，验证三种来源的合成通知入箱、重复去重、验证码过滤、文字分享预填和日程入口。模拟器测试时云端识别关闭。vivo 上的真实通知、DeepSeek 鉴权、锁屏提醒与学校同步仍以真机结果为准。[1.7.0 发布记录](RELEASE.md)

后续按阶段交付，每阶段完成后停下来验收。界面沿用已确认的简约周课表。旧视觉方案归档于 `docs/design/`。涉及北理工适配的新调研先查 [best-of-BITs](https://ydx-2147483647.github.io/best-of-bits/) 并核实对应项目。
