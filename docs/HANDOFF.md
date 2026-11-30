# 轻课北理工版开发交接

更新于 2026-11-26（北京时间）。当前交付为 **轻课 1.8.1**。下一步在 vivo X300 Ultra（Android 16）上验收周次校准、粘贴后清理及三种消息来源。

## 当前交付

| 项目 | 当前状态 |
| --- | --- |
| 手机安装包 | [Qingke-1.8.1.apk](../dist/Qingke-1.8.1.apk)，1,908,155 字节，ARM64，正式签名 |
| 应用标识 | `com.lzx21.schedule`，`versionCode 28`，Room 数据库版本 8 |
| 安装方式 | 覆盖现有轻课，沿用课程、个人日程、设置和识别草稿。安装后点「同步」校准学校周次 |
| 开发目录 | `C:\Users\lzx21\Documents\schedule`。本次在该目录未检测到 Git 仓库，交接以本地文件和已签名 APK 为基准 |

安装包 SHA-256 已与发布记录核对一致。

```text
d6ec2894a434e4401d02ad13533d44c23dde27a936f3d89cf42a074024c13c3e
```

天津大学版「天王老子」是独立应用，包名为 `com.lzx21.schedule.tju`。它与轻课共用部分日程和消息代码，各有自己的学校登录、应用数据和通知授权。天津大学版的交付与维护见 [天大版记录](TJU-LITE.md)。

## 三条主要流程

- **课表同步。** 北理工版通过原生 HTTP 处理校园网直连或 WebVPN 路由以及学校登录。图形验证码与短信验证在同步界面由用户完成。应用读取所选学期第 1 周周一和主课表 JSON，以学校日期解释课程周次。校历和课表在同一事务保存，采集或校验失败时保留旧课表。同步进度按阶段显示，保存后提示成功。[完整架构](../ARCHITECTURE.md)
- **日程与提醒。** 首页空白时段可快捷新建，日程页可以查看今天、本周、截止待办。开始时间用日期选择器和时分滚轮调整。每天、工作日、每周、每月重复均设总次数，编辑和删除作用于整个系列。课程默认提前 30 分钟、日程提前 10 分钟。提醒触发时若有另一门课或日程进行中，发送静音通知。空闲时按设置响铃，可用本地音频。待办的截止日期与日程的开始时间分别保存。[需求说明](REQUIREMENTS.md)
- **消息收件箱。** 用户授权并开启来源后，应用读取微信、QQ、钉钉新通知中的消息行或可见正文，在本地筛选和去重。自动 AI 识别默认关闭，用户可以逐条发送或开启自动识别。生成结果可修改后保存，明确且无冲突的事项可按单独设置自动加入。漏读可粘贴或通过安卓分享补录。本次粘贴至少保存一项且草稿全部处理后清空输入，如果系统剪贴板仍是提交时的同一条纯文本，也一并清除。[收件箱说明](features/BIT-MESSAGE-INBOX.md)

## 代码入口

| 改动范围 | 建议先看的文件或目录 |
| --- | --- |
| 北理工首页、学校同步、依赖装配 | `app/src/bit/java/com/lzx21/schedule/` 内的 `MainActivity.kt`、`ScheduleApplication.kt`、`platform/importer/`、`platform/refresh/` |
| 学校认证、校历和课表 JSON | `app/src/bit/java/com/lzx21/schedule/platform/bit/` 内的 `BitTeachingCenterClient.kt`、`BitJsonCourseParser.kt`、`BitHttp.kt` |
| 通知监听、筛选、收件箱 | `core/src/main/java/com/lzx21/schedule/messages/`。两版共用 `TjuMessageInboxActivity` |
| 今天、本周、截止待办界面 | `core/src/main/java/com/lzx21/schedule/ui/agenda/` |
| 日程、草稿、待办、提醒与迁移 | `core/src/main/java/com/lzx21/schedule/` 下的 `domain/`、`data/`、`platform/reminder/`，数据库入口为 `TimetableDatabase.kt` |

修改共用业务逻辑时同时检查 `:app` 和 `:tju-app`。学校登录及课表采集改动先明确是哪一版。数据库升级补充迁移，保留已有数据。学校账号、API 密钥及发布签名材料通过各自的本地配置保管，交接时仅传递源码、文档和需分发的安装包。[完整架构](../ARCHITECTURE.md)

## 构建与发布

从项目根目录使用 PowerShell 7.2 或更高版本。现有 Windows 环境使用 Android Studio 自带 JBR，SDK 位于 `android-sdk/`，Gradle 缓存位于 `.gradle-user-home/`。正式包由 `tools/build-release.ps1` 构建和签名，它会检查签名升级链和 APK 完整性。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$env:JAVA_TOOL_OPTIONS = '-Duser.home=C:\Users\lzx21'
$env:GRADLE_USER_HOME = Join-Path (Get-Location) '.gradle-user-home'
.\gradlew.bat --offline --console=plain :core:testDebugUnitTest :tju-app:compileReleaseKotlin
.\tools\build-release.ps1 -Offline
```

正式更新递增 `versionCode` 并沿用既有签名。受限环境下若测试缓存拒绝访问，先核对用户目录和运行权限。模拟器使用 `tools/start-emulator.ps1` 启动 `emulator-5562`，通过 `-PqingkeEmulator=true` 构建 x86_64 实验包。实验包仅供模拟器使用，手机交付取 `dist/` 下的正式包。[发布与签名](RELEASE.md) · [模拟器配置与诊断](EMULATOR-DEBUGGING.md)

## 验收顺序

1. **覆盖安装与学校同步。** 打开 1.8.1 后点「同步」，选取一门错周课程核对教务系统日期，同时确认已有个人日程的实际日期。失败时记录版本、停留百分比和提示文字。
2. **粘贴补录。** 粘贴一条带日期和时间的安排，识别并保存，确认输入框清空。再试一次，在识别过程中复制另一段文字，保存后确认新复制的内容仍可粘贴。
3. **三款真实应用的通知。** 在「收件箱 → 识别设置」授予通知使用权，选择来源并在手机填写 DeepSeek 密钥。先保持自动加入关闭，检查多行安排、简短通知和普通聊天的入箱结果，再核对识别时间和修改保存。

1.8.1 的北理工模块 79 项、共享模块 222 项自动测试通过。天大模块 release Kotlin 编译通过。北理工 release Lint 为 0 错误、8 项警告。Android 16 模拟器使用正式包从 1.7.0 覆盖升级，首页、收件箱和粘贴入口均可打开。真实校历、vivo 通知和手机云端识别待验收。[1.8.1 发布记录](RELEASE.md)

后续按阶段交付，每阶段完成后停下来验收。界面沿用已确认的简约周课表。旧视觉方案归档于 `docs/design/`。涉及北理工适配的新调研先查 [best-of-BITs](https://ydx-2147483647.github.io/best-of-bits/) 并核实对应项目。
