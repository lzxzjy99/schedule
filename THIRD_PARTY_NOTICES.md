# 第三方代码说明

## 当前版本（1.5.0兼容版）

兼容版新增未经修改的Mozilla GeckoView160.0.20261104181552（MPL2.0）。完整许可随APK位于assets/third-party/geckoview-MPL-2.0.txt；上游源码地址与版本说明在同目录geckoview-NOTICE.txt。引擎内部第三方声明保留在原版omni.ja。

- 官方制品：https://maven.mozilla.org/maven2/org/mozilla/geckoview/geckoview/160.0.20261104181552/
- 对应完整源代码：https://hg.mozilla.org/releases/mozilla-release/archive/d84e7a6936554efe26097d9d9b24a0e11330e630.zip
- Java源代码：https://maven.mozilla.org/maven2/org/mozilla/geckoview/geckoview/160.0.20261104181552/geckoview-160.0.20261104181552-sources.jar

应用的引擎适配和固定内容脚本为独立文件，未修改Mozilla代码。不包含历史BIT AutoLogin派生SourceID协议，认证由官方网页处理。其他依赖由Gradle声明。

## 历史版本（1.3.0—1.3.1）

- 来源：https://github.com/windlandneko/bit-autologin
- 参考提交：`ad568bb03353fdbd0fec7821494fa693e632295c`
- 原作者：windlandneko，Copyright (c) 2026，MIT许可。
- 曾改编SourceID状态读取、Web Crypto AES、风险令牌与表单流程；未采用用户脚本UI、明文配置或WebVPN转换。
- 原派生脚本、完整MIT许可和专属测试一并保存在本地忽略目录`.local-research/retired-auth-1.3.1/`；旧APK仍保留当时打包的许可。

BIT101-Android、BIT-Login与bit-admin/bit-sso只用于方案比较，未复制或打包其代码。

## 天津大学轻量验证版0.1.0

`tju-app`不依赖或分发Mozilla GeckoView、omni.ja或北理工网页脚本。Kotlin/Compose/Room等依赖沿用Gradle声明。研究参考当前`twtstudio/WePeiYang-Flutter`文档、登录/取课表流程和12节时刻事实；未复制其GPL-3.0-or-later源码或资源，不依赖其加密/验证码服务。参考来源与适用性见docs/TJU-LITE.md。
