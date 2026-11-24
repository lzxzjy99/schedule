# Android 16 模拟器诊断

2026-11-17，用户选择先在电脑配置安卓模拟器，以定位1.5.0登录后无法读取/保存课表的问题。模拟器仿真标准Android16，不能完整复现vivo厂商的后台管理与图形驱动。

## 已配置环境

- Google官方Android Emulator37.2.13，WHPX硬件加速检测通过。
- Android16/API36、Google APIs x86_64系统镜像rev7，Pixel7显示配置1080×2400、4GB内存、4核；上海时区。
- 项目专用AVD：`.local-research/android-avd/qingke_api36.avd`，设备`emulator-5562`。
- 已构建、安装并运行release业务配置的x86_64实验室包。`-PqingkeEmulator=true`只显式切换模拟器架构和实验室签名，默认手机发行仍为arm64/正式发布脚本。
- 模拟器窗口为交互窗口，学校登录与验证码由用户在其中完成，不使用聊天中的旧密码，不复制桌面浏览器Cookie。

## 实际复现与修复

原1.5.0在真实模拟器首次后台渲染时闪退，堆栈为EnginePageView中ImageReader.acquireLatestImage：producer输出0x2，接收器固定0x1，不匹配。证据保存在忽略目录`.local-research/emulator/app-crash-filtered.log`。这是一条确定的运行时缺陷，不能直接声称是vivo读取失败的唯一原因。

1.5.1诊断代码将仅用于离屏布局、立即丢弃帧的接收器改为ImageFormat.PRIVATE，不强行指定CPU可读RGBA格式。实际检查由`tools/emulator-smoke.py --sync --require-bridge --screenshot`触发真实首页同步按钮并观察进程与该进程的崩溃缓冲；结果在`.local-research/emulator/startup-smoke.json`。该检查不是模拟返回值，也不代表学校登录、课表采集或保存已经通过。

源码versionCode24/versionName1.5.1用于修复验证，当前实验室APK为`.local-research/emulator/Qingke-1.5.1-x86_64-lab.apk`；现已生成沿用正式签名的手机1.5.1（见dist与发布说明）。原手机`dist/Qingke-1.5.0.apk`保持不变，SHA-256仍为`8292c7a35ac9d99dc40044e79f05135a13480b502c6a931715d9e6e40a37c522`。

补充定位到内置扩展缺少`geckoViewAddons`权限：Mozilla同版本WebExtension.java的消息接口文档明确要求该权限。它是引擎内置扩展权限，不是新增Android危险权限。缺失会使页面可登录但原生数据端口不可用。已补齐并将扩展版本升到1.5.1，避免既有安装保留旧权限。

实际模拟器验证：点击同步后主进程连续20秒稳定、无FATAL EXCEPTION，真实SSO及门户均出现PORT_CONNECTED，已显示学校登录页与自动登录设置。日志只记录阶段、获准主机和连接布尔值，不记录表单、会话参数或课表。随后用户完成登录并进入课表，实际采集保存成功并返回首页；已有会话的第二次后台同步同样成功。首次人工导航晚于超时预算，曾需点击重试，现已补充晚到有效课表后自动恢复读取规则及对应单元回归。

## 后续操作

本轮已完成模拟器中的学校真实课表读取、学期核对、解析及保存，以及已有会话的后台再次同步。下一步在vivo覆盖安装1.5.1，核对手机上同一流程。无需把密码发到聊天。模拟器数据可能包含本地登录状态，只留在忽略目录，不作为公开交付物分享。

以后重新打开：

```powershell
.\tools\start-emulator.ps1
```

重建实验室包（不会自动写入dist手机包）：

```powershell
.\gradlew.bat '-PqingkeEmulator=true' :app:assembleRelease
```

启动/后台渲染检查会关闭并重新打开模拟器里的轻课，不清理应用数据；不要在正在填写登录表单时运行：

```powershell
python .\tools\emulator-smoke.py --sync --require-bridge --screenshot
```

普通模拟器未连接时脚本不触碰真实手机，固定针对本项目设备emulator-5562。截图与日志仅存在本地忽略目录，未发送给外部模型。

登录后只读检查可运行`tools/inspect-emulator-sync.py`，它不关闭应用、不读取网页/表单，只汇总固定连接事件、采集请求次数。登录过程中不要运行会重启应用的startup检查。

## 实际端到端结果

- 用户本人完成模拟器登录，不读取/复制密码或Cookie。
- `.local-research/emulator/import-attempt.png`显示真实课表进入轻课首页，并显示“同步成功，课表已更新”。
- `.local-research/emulator/background-second-sync.png`显示已有会话的后台同步完成，提示“课表已是最新”。
- 原生跟踪记录了真实read与semester操作；截图和完整表格不加入常规测试或APK。
- 250项完整release回归通过，0失败/错误/跳过；Release Lint 0错误/12项提示。正式签名、升级链、通信权限、脚本、原生库和16KB对齐核验通过。
- 手机交付`dist/Qingke-1.5.1.apk`，204,196,568字节（约204 MB），SHA-256 `36f5a916fc281c703fd4ac3152e6ee5a5d7d9e4a136ad7ec26af2b09df7e47f7`。

这些结果覆盖Android16通用系统，仍不等同vivo真机或过期会话重新登录通过。完整手机验收、提醒与厂商后台规则按原流程核对。
