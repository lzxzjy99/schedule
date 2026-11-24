# 开发环境检查

最近检查日期：2026-11-02（Asia/Shanghai）。当前交付轻课1.2.1 / versionCode 17，补充前台同步成功提示。现有244项release JVM测试通过，Lint 0错误/1项既有提示；签名及升级链核验通过，手机实际提示待用户确认。下文保留历史记录。

## 检查结果

| 项目 | 实际检查结果 | 判断 |
| --- | --- | --- |
| 系统 | Windows x64，系统版本字符串 `10.0.26200` | 可采用 Windows 版开发工具；未根据版本字符串推断系统产品名称 |
| Android Studio | 已安装在 `C:\Program Files\Android\Android Studio`；`product-info.json` 与 `build.txt` 一致为 `AI-262.9437.185.2621.16467767` | Rabbit 1（2026.2.1），已实际启动 |
| Studio 自带 JBR | `jbr\bin\java.exe` 实测 OpenJDK `25.0.3`，Runtime `25.0.3+-15898627-b508.16` | 已用于 Gradle 9.3.1 / AGP 9.1.0 的实际构建 |
| Java 开发工具 | `E:\Java\NewNewjava`，`java` 与 `javac` 实测均为 `1.8.0_311` | 原有 JDK 8 保留；Studio 自带 JBR 已另行安装 |
| Java 命令与环境变量 | PATH 无 java、javac；JAVA_HOME、JDK_HOME 未配置 | 后续项目可以显式使用 Studio 自带 JDK |
| Android SDK | 当前目录 `C:\Users\lzx21\Documents\schedule\android-sdk`；命令行工具 22.0、Android 16 / API 36 revision 2、Build Tools 36.0.0、Platform Tools 37.0.1 | 基础组件安装成功，平台包及工具已验证；IDE 全局路径待设置 |
| adb、sdkmanager、emulator | sdkmanager 22.0；adb 1.0.41 / 37.0.1-15733141 版本命令成功；emulator 尚未安装 | adb 在标准执行权限下正常，设备连接与模拟器检查待进行 |
| 虚拟设备 | 默认 `.android\avd` 目录不存在，ANDROID_AVD_HOME 未配置 | 默认位置未发现已配置的 AVD |
| 手机连接与运行 | adb 版本已验证，尚未运行 devices 或启动 adb server；用户反馈基础 APK 可在手机打开 | 已有用户侧基础运行反馈，尚未代测连接、0.2.0 校方登录或课表读取 |
| Gradle | 工程 Wrapper 9.3.1 已下载并核对官方校验值；发行包由 Wrapper 校验 | 已实际完成 Debug 构建与 Lint，不需要全局 Gradle |
| 工作区所在 C 盘剩余空间 | 检查时约 569 GB | 空间可用于后续安装和构建 |
| 内存、固件虚拟化 | 当前受限查询未返回有效信息 | 尚未验证，不能将空值当作零内存或未开启虚拟化 |

## 已验证的 Java

通过绝对路径实际执行了版本查询：

```powershell
& 'E:\Java\NewNewjava\bin\java.exe' -version
& 'E:\Java\NewNewjava\bin\javac.exe' -version
```

结果分别为 Java `1.8.0_311` 和 javac `1.8.0_311`。该 JDK 可供已有 Java 8 项目使用；安卓工程计划使用 Android Studio 提供的兼容 JDK，不必替换现有 Java 8。

另外发现同版本的独立 JRE 和 JDK 内嵌 JRE。这些运行时不作为后续安卓构建工具。

## 官方安装包信息

已核对 [Android Studio 官网](https://developer.android.com/studio)及 [Google 官方更新元数据](https://dl.google.com/android/studio/patches/updates.xml)。用户已明确阅读并同意 SDK 许可协议，安装包已下载并校验通过，用户随后完成 IDE 安装。此前 SDK Setup 显示默认路径但组件不可用；后续按用户要求放置命令行工具，结果见文末。IDE 向导配置是否已保存尚未复核。

| 项目 | 官网信息 |
| --- | --- |
| 发布通道 | 稳定版（release） |
| 版本 | Android Studio Rabbit 1，2026.2.1 |
| Windows 文件名 | `android-studio-rabbit1-windows.exe` |
| 构建号 | `AI-262.9437.185.2621.16467767` |
| 大小 | 官网约 1.5 GB；下载响应标注 1,511,692,296 字节 |
| 官网 SHA-256 | `4c26f92e0e78adb1381c9a76597dbd5f6bce13d2ff2bf88cd2b57d425d685f3d` |

官网提供的安装包链接为：

<https://edgedl.me.gvt1.com/android/studio/install/2026.2.1.8/android-studio-rabbit1-windows.exe>

下载前，用户已明确阅读并同意官网展示的 Android Software Development Kit License Agreement，并授权继续下载。官网原文：

> Before downloading, you must agree to the following terms and conditions.

协议第 2.1 条要求先同意许可才能使用 SDK。已收到用户明确确认，下载和校验均已完成。

### 本地文件与实际验证结果

- 文件：`C:\Users\lzx21\AppData\Local\Temp\schedule-setup\android-studio-rabbit1-windows.exe`。
- 实际长度：1,511,692,296 字节，与官网信息一致。
- 实际 SHA-256：与上表官网公布值完全一致。
- Windows Authenticode：`Valid`，状态信息为 `Signature verified.`。
- 签名主体：`CN=Google LLC, O=Google LLC`；证书有效期为 2024-04-08 至 2027-04-11。
- 签名验证报告：同目录下的 `android-studio-rabbit1-windows.verification.json`。
- 已实际启动安装程序，并通过窗口截图确认出现过 `Welcome to Android Studio Setup` 欢迎页。
- 安装期间观察到默认路径 `C:\Program Files\Android\Android Studio`，用户随后报告完成安装，现已通过实际文件、版本元数据和运行窗口验证安装成功。
- 已实际运行 Studio 自带的 `jbr\bin\java.exe -version`，得到 OpenJDK `25.0.3`。
- 用户已离开使用统计选择页，未核实其具体选择，也未代用户调整该隐私设置。
- 已在 `Install Type` 页保留默认的 `Standard`，点击一次 Next 后，截图确认进入 `Verify Settings` 页。
- 此前预览显示 Setup Type 为 Standard，SDK Folder 为 `C:\Users\lzx21\AppData\Local\Android\Sdk`，但未列出具体平台或组件版本。
- 从配置确认页点击 Next 后进入组件检查页，未出现新的许可页。展开详情后实际看到 `Nothing to do!`、`Android SDK is up to date.` 和红字 `SDK emulator directory is missing`。
- 文件系统复核确认默认 SDK 根目录仍不存在，platforms、build-tools、platform-tools、cmdline-tools、emulator、system-images、licenses 目录及 adb、emulator 可执行文件均不存在。不能将向导的通用“up to date”提示当作安装成功。

## SDK 首次配置异常

已只读核对 `C:\Users\lzx21\AppData\Local\Google\AndroidStudio2026.2.1\log\idea.log`，找到以下日志链（日志日期 2026-10-19）：

- 15:52:54，下载 Google SDK 仓库清单时出现 `IO exception while downloading manifest`。
- 异常为 `SSLHandshakeException: Remote host terminated the handshake`，底层为 `EOFException: SSL peer shut down incorrectly`。
- 随后提示 emulator、platform-tools 及 API 37 平台包不可用。这里是向导尝试查询的包，并不代表包已安装或项目已选定 SDK 版本。
- 16:07:08，向导报告 `SDK emulator directory is missing`。

目前可确认仓库清单的 TLS 连接被中断，所需组件未能正常解析，实际 SDK 仍未安装。具体是代理、网络或服务端连接问题尚未确定；本轮未修改网络、证书或系统设置，也未实施修复。

## SDK 仓库连通性对照

以下是 IDE 内重试之前完成的只读连通性诊断记录，请求仅访问公开清单，未安装组件。之后的实际界面重试结果记录在下一节。

### 当前网络配置证据

- Android Studio 保存的 `proxy.settings.xml` 中，`HttpConfigurable` 的保存选项为 `USE_PROXY_PAC=true`，即自动检测/PAC；未见手动代理主机与端口。保存配置不能单独证明 IDE 实际采用的请求路径。
- Windows Internet Settings 的 `ProxyEnable=0`，未设置代理服务器或 PAC URL；WinHTTP 显示 Direct access。
- 当前命令环境没有 HTTP_PROXY、HTTPS_PROXY、ALL_PROXY。NO_PROXY 存在，未展开记录。
- 本机 Clash Verge 与其内核正在运行；从进程监听信息确认内核在 `127.0.0.1:7897` 监听。未改变代理程序、系统代理或 IDE 设置。
- 未发现 Studio 自定义 trustStore 或 TLS 参数覆盖；当前没有足够证据认定缺少证书。

### 实际请求结果

请求只读取 Google 官方 SDK 清单，保留默认 TLS 验证。代理请求仅对该次请求显式指定已有本机端口，不保存任何设置。

| 客户端 | 清单 | 请求路径 | 实际结果 |
| --- | --- | --- | --- |
| curl / Windows TLS | repository2-3.xml | 直连 | HTTP 200，application/xml，421,568 字节，TLS 验证结果为 0 |
| curl / Windows TLS | repository2-3.xml | 本机代理 127.0.0.1:7897 | HTTP 200，application/xml，421,568 字节，TLS 验证结果为 0 |
| Studio 自带 JBR 25 | repository2-3.xml | 直连 | HTTP 200，TLS_AES_256_GCM_SHA384，响应以 XML 开头 |
| Studio 自带 JBR 25 | repository2-3.xml | 本机代理 127.0.0.1:7897 | HTTP 200，TLS_AES_256_GCM_SHA384，响应以 XML 开头 |
| Windows HTTP | repository2-4.xml | 直连 | HTTP 200，根节点为 sdk-repository，319 个 remotePackage |
| Studio 自带 JBR 25 | repository2-4.xml | 直连 | HTTP 200，TLS_AES_256_GCM_SHA384，响应以 XML 开头 |

清单地址分别为 `https://dl.google.com/android/repository/repository2-3.xml` 和 `https://dl.google.com/android/repository/repository2-4.xml`。

所读取的新版清单包含 platform-tools、emulator、cmdline-tools;latest。该响应未列出精确的 `platforms;android-37` 条目；这不能用来断言所有预览或变体渠道都不可用，也不能解释之前的 TLS 错误。项目平台版本应在下一步依据实际可用的稳定组件确定。

Java 诊断通过临时源文件 `C:\Users\lzx21\AppData\Local\Temp\schedule-setup\SdkConnectivityProbe.java` 执行，仅访问上述公开清单，并使用标准 HttpsURLConnection 验证。

### 结论与边界

当前测试时刻，官方清单与 Studio 自带 Java 的 HTTPS 访问均可用，直连与已运行的本机代理路径都成功。尚不能认定系统代理关闭是先前故障的原因，也不能把独立请求成功等同于 IDE 的 SDK 加载已经修复；IDE 的实际自动代理解析、其他请求及组件压缩包下载仍待验证。

随后保持现有设置完成一次 IDE 内重试，结果如下。未更换证书、修改代理或降低 TLS 验证。

## IDE 内重试结果

- 在失败的首次向导中点击 Finish，进入 `Welcome to Android Studio`。
- 从 `More Actions > SDK Manager` 打开 `Settings > Languages & Frameworks > Android SDK`。
- 已在真实截图中看到平台列表，包括 Android 17.0 的 API 37.2、37.1、37.0，以及 Android 16.0 的 API 36.1、36.0 等条目，状态均为 `Not installed`。列表包含预览等不同渠道，具体平台选择仍需核对。
- Android SDK Location 输入框为空，界面提示 `The Android SDK location cannot be at the filesystem root.`。这是当前未设置有效路径的界面状态，不能据此断言已配置成磁盘根目录。
- 因路径无效，安装选项不可用；尚未选择组件、点击 Apply 或安装包。
- 在该次清单重试时，默认目录 `C:\Users\lzx21\AppData\Local\Android\Sdk` 尚不存在；后续目录准备结果见下一节。
- 只读核查 `idea.log` 的新记录至 17:02:08，未见这次 SDK Manager 加载新增的仓库清单、TLS 或网络错误；此前 15:51—15:52 的错误不能用来认定本次重试失败。

本次可确认组件清单在 IDE 中已经可见，接下来需要设置有效的 SDK 目录，再选择实际提供的稳定平台和必要工具。组件压缩包下载、安装与构建仍待验证。

## SDK 目录准备与当前编辑向导

- 从 SDK Manager 的 Edit 入口打开 `SDK Setup > SDK Components Setup`。
- 路径栏自动填入 `C:\Users\lzx21\AppData\Local\Android\Sdk`，与已确定的目标一致。
- 已实际创建该目录，文件系统复核确认它存在且为空，没有 adb 或任何 SDK 包。
- 窗口中 Android SDK 与 Android 17.0 / API 37.0 标记为 `unavailable`，总下载量为 0 B；尚未选择组件或点击 Next/Finish 提交该向导。
- 因此当前完成的是目录准备与向导路径核对，不能认定 IDE 的全局 SDK 路径已保存或 SDK 安装成功。
- 17:25:17 的新日志确认 IDE 使用上述默认路径，同时报告 emulator、platform-tools、platforms;android-37.0 依赖包不可用。没有这次新增的仓库下载或 TLS 错误证据，unavailable 的具体原因仍待核查。

本步仅创建空目录与读取界面，没有下载或安装 SDK 包，也没有修改代理、证书或系统环境变量。

## 检查范围

- Android Studio 的 Program Files、用户安装目录、安装登记、PATH 和开始菜单。
- Java、Android 和虚拟设备相关的指定环境变量。
- 常见 JDK 安装目录、Java 安装登记，以及磁盘根目录中名称明确的开发工具文件夹；发现 `E:\Java` 后进行了有限深度核查。
- 默认 Android SDK、AVD 目录以及开发命令的位置。

未进行全盘递归搜索。如果用户已有自定义位置的 Studio 或 SDK，应先提供路径并核查，再决定是否安装。

## 命令行工具放置与验证

用户下载并提供 `C:\Users\lzx21\Downloads\commandlinetools-win-15859902_latest.zip`，明确要求代为放到正确目录。

- 实际文件大小 155,655,386 字节；本地 SHA-256 为 `90ae805d20434428bffcb699c290860f19bb5f66a67e6b330067e3de801fb04a`，仅作为本地记录，本步未对照官网散列值。
- 只读检查 ZIP 的 330 个条目，唯一顶层为 `cmdline-tools`，未发现路径穿越、绝对路径或符号链接条目。
- 经临时目录解压后，命令环境显示该文件夹位于 `C:\Users\lzx21\AppData\Local\Android\Sdk\cmdline-tools\latest`，没有覆盖已有工具；后续确认该路径的写入被重定向，真实默认路径并未就绪，纠正见下一节。
- 已确认 `latest\bin\sdkmanager.bat`、`latest\lib` 和 `latest\source.properties` 存在；版本元数据为 22.0。
- 使用 Studio 自带 JBR，实际执行 `sdkmanager.bat --version`，返回 22.0、退出码 0。JAVA_HOME 仅在该验证进程中指定，没有修改系统环境变量。
- 工具提示 sdkmanager 已弃用，替代入口是同目录的 `android`，SDK 管理命令为 `android sdk`。这是工具迁移提示，本次版本查询正常完成；下一步安装命令需先核查新入口用法。
- 本步仅放置并验证命令行工具；没有安装平台、build-tools、platform-tools 或模拟器，也没有执行应用构建或应用测试。

## AppData 路径重定向与纠正

用户在资源管理器打开默认 SDK 路径时收到“Windows 找不到”提示。只在命令环境执行 Test-Path（包括 require_escalated）会得到存在，之前据此报告默认路径已放好不准确。

- 命令环境身份为 `CodexSandboxOffline`，包标识为 `OpenAI.Codex_2p2nqsd0c76g0`。
- 实际文件位于 `C:\Users\lzx21\AppData\Local\Packages\OpenAI.Codex_2p2nqsd0c76g0\LocalCache\Local\Android\Sdk`。
- 该路径与命令环境所见默认路径的 sdkmanager.bat 文件 ID 相同；通过 Windows 资源管理器也实际看到了缓存目录中的 Android 文件夹。
- 尝试通过资源管理器复制时，尚未完成复制就发生用户输入及窗口关闭，未将此尝试记为完成。
- 已改将工具复制到工作区 `C:\Users\lzx21\Documents\schedule\android-sdk`，此目录避开 LocalAppData 重定向；没有覆盖现有目录，也没有修改系统设置。
- 已检查新目录的 141 个文件及版本元数据，并从新路径实际运行 sdkmanager.bat --version，返回 22.0、退出码 0。该新路径尚待用户资源管理器确认；没有再次声称默认 AppData 路径已经修复。
- SDK 二进制目录已加入 .gitignore，后续应在 IDE 和所有安装命令中统一使用工作区的 SDK 路径。

## 基础 SDK 安装与验证（2026-10-20）

用户要求继续工作。核查 sdkmanager 22.0 的实际帮助后，确认旧入口仍支持安装，只带弃用提示。新 android.exe 在受限进程中无法创建运行目录，因此本步采用已经验证的 sdkmanager 参数。

- 从 Google 官方仓库 stable 通道安装 `platforms;android-36`、`build-tools;36.0.0` 和 `platform-tools`，SDK 根目录显式指定为工作区路径。
- 仅本次安装请求通过现有代理 `127.0.0.1:7897`，没有修改系统或 IDE 代理设置，使用正常 HTTPS 验证。
- 安装提示 `android-sdk-license` 时，依据用户此前明确阅读并同意 SDK 许可的授权接受该协议；未执行面向所有可用包的批量许可接受。
- 安装命令实际结束，退出码为 0。最终安装版本：Android 16 / API 36 revision 2、Build Tools 36.0.0、Platform Tools 37.0.1，另保留原命令行工具 22.0。
- 三个组件均有 package.xml；android.jar 长度为 27,768,026 字节，作为 ZIP 实际读取并找到 `android/app/Activity.class` 与 `android/os/Build.class`。
- aapt2 version 返回 `2.20-13193326`，退出码 0。
- 使用 Studio 自带 JBR 运行 D8 --version，返回 `8.10.9-dev`，退出码 0。
- adb 在受限进程中因用户主目录解析失败尝试创建 `\\.android`，报 Permission denied；仅设置 ANDROID_USER_HOME 不能解决。以标准权限边界外执行同一个 adb version 后成功，退出码 0，返回 Android Debug Bridge 1.0.41、37.0.1-15733141。该结果说明无需重装 adb，但不保证所有受限进程下的 adb 命令可用。
- 未更改持久环境变量、未启动 adb server、未连接设备或安装模拟器。用于诊断的工作区空 .android 目录已移除。

这是基础组件安装和工具启动验证，不是应用构建、自动化测试或手机运行验证。

## 基础安卓工程与 APK 验证（2026-10-20）

用户继续后，在工作区创建单 app 模块的 Kotlin / Compose 工程。当前实现仅包含启动 Activity、中文开发预览页面、随系统切换的浅深主题与启动图标，未预建空业务层，未请求网络或通知权限。

### 已核对的构建组合

| 项目 | 固定版本或配置 |
| --- | --- |
| AGP / Gradle | 9.1.0 / 9.3.1 |
| Kotlin | AGP 内置 2.2.10，不再应用独立 Kotlin Android 插件 |
| Compose 编译器插件 / BOM | 2.2.10 / 2025.10.01 |
| activity-compose | 1.11.0 |
| 构建运行时 / 字节码目标 | Studio JBR 25.0.3 / Java 与 Kotlin 17 |
| SDK | minSdk 26、compileSdk 36、targetSdk 36、Build Tools 36.0.0 |
| namespace / applicationId | com.lzx21.schedule |

版本以兼容和实际构建验证为准，并非追逐当前最新版本。依据已实际读取的 [AGP 9.1 兼容表](https://developer.android.com/build/releases/agp-9-1-0-release-notes)、[Gradle 9.3.1 Java 兼容表](https://docs.gradle.org/9.3.1/userguide/compatibility.html)、[AGP 内置 Kotlin 说明](https://developer.android.com/build/migrate-to-built-in-kotlin)及 [Compose 编译器设置](https://developer.android.com/develop/ui/compose/compiler)。相关版本 Maven POM 均实际返回 HTTP 200。

Wrapper 文件来自 Gradle 官方 GitHub v9.3.1 标签，JAR SHA-256 对照官方发布值为 `b3a875ddc1f044746e1b1a55f645584505f4a10438c1afea9f15e92a7c42ec13`。发行包校验值 `b266d5ff6b90eada6dc3b20cb090e3731302e553a27c5d3e4df1f0d76beaff06` 已写入 gradle-wrapper.properties。

### 实际构建与检查

- 本机 local.properties 配置工作区 SDK，Windows 盘符冒号按 Lint 要求转义为 `C\:/...`；文件已忽略，不把本机路径纳入版本控制。
- 构建进程显式使用 Studio JBR 与工作区 `.gradle-user-home`，没有修改持久 JAVA_HOME 或系统代理。
- 首次联网构建使用现有 HTTP 代理 127.0.0.1:7897，单个 Google Compose AAR 下载出现 TLS 握手中断；同一官方地址恢复 HTTP 200 后重试下载并完成编译。
- 初次 Lint 发现本机 SDK 路径格式错误，现已修复；启动图标移到符合 minSdk 的资源目录并移除旧空目录。目录调整后曾遇到增量资源索引未更新，干净构建后消除。
- 实际执行 `:app:clean :app:assembleDebug :app:lintDebug --offline`，BUILD SUCCESSFUL，退出码 0，47 项任务执行，约 21 秒。清理对象预先核对为工作区内的 app/build 生成目录。
- 清理旧空目录后再次运行 `:app:lintDebug --offline --rerun-tasks`，BUILD SUCCESSFUL，退出码 0，约 16 秒。最终 XML 报告为 0 错误、1 条 DataExtractionRules 警告；没有添加 baseline 或抑制项来隐藏问题。
- 剩余警告提示 Android 12 及以上需要明确云备份与设备迁移策略。当前无持久业务数据，保留 allowBackup=false；待 Room 落地后补充实际迁移规则。不能据此声称所有厂商设备迁移均已禁止。
- 构建还出现 SDK XML 版本与原生调试库未剥离提示，未阻断实际构建；未为此增加 NDK 或更改依赖组合。

最终产物：`C:\Users\lzx21\Documents\schedule\app\build\outputs\apk\debug\app-debug.apk`，11,106,225 字节，SHA-256 为 `9e1ccd0d2138e55e468313ba58f6243205befb0e92cd341e16355d7c3f771560`。

使用 aapt2 实际读取 APK 元数据与打包 Manifest：应用名“轻课表”、包名 com.lzx21.schedule、版本 0.1.0（versionCode 1）、最低 API 26、目标 API 36、启动 Activity 为 com.lzx21.schedule.MainActivity。apksigner verify 返回 Verifies、v2 签名有效，退出码 0。

这验证了工程构建、静态检查和 APK 完整性。没有运行手机或模拟器，没有验证显示效果、学校导入、数据库、日程或提醒；当前也没有业务逻辑单元测试。实际构建日志保存在已忽略的 `.gradle-user-home`，HTML 检查报告位于 app/build/reports/lint-results-debug.html。

## 手机反馈与课表读取预览版（2026-10-20）

用户报告通过手机下载基础 APK 后可以打开。这是用户侧的基础运行确认，不是代理通过 adb 完成的测试；没有据此推断手机品牌、系统版本或校方登录兼容性。

本步增加独立的课表导入 Activity、WebView 会话适配、内存中的 ViewModel/StateFlow 状态和文字预览，版本为 0.2.0（versionCode 2）。首页可以进入校方入口，用户自行登录并打开本科生“我的课表”，页面加载后主动触发读取。

- 顶层导航只允许 HTTPS 的 sso.bit.edu.cn、jxzxehall.bit.edu.cn、jxzxehallapp.bit.edu.cn，禁止 userinfo、非标准端口、伪造域名及编码路径。
- 读取额外限定在 jxzxehallapp 的已知 wdkbby 应用路径与 /xskcb 路由；界面仅显示批准的主机名，不输出会话 URL 或查询参数。
- WebView 禁止文件访问、内容访问和混合内容，没有添加 JS/native 通用桥，SSL 错误取消加载；本机应用声明 INTERNET 权限。校方页面所需 JavaScript 和 DOM 存储在该 WebView 启用。
- 登录会话由 WebView 管理，与电脑浏览器不共享。应用未读取或记录密码、Cookie、登录票据和存储数据；不承诺 WebView 会话数据会因关闭页面自动全部清除。
- 提取脚本只处理可见的语义 table、role=table 或 role=grid，先识别独立周一至周五的表头，再读取匹配区域；不抓取 document.body、HTML、输入值、脚本、链接参数或整个页面文字。
- 读取行数、列数、单元格长度、总文本量的上限与星期标签由同一 Kotlin 校验器提供给脚本。多区域、超限、未知结构、跳转和超时均返回固定问题，不静默截断，也不使用原始网页错误文本。
- 当前只提供原网页周课表文字预览，尚不解析为课程记录或写入数据库。预览不落盘，未排课程和调课侧栏仍待适配。
- 未恢复出此前浏览器 DOM 输出中的确定选择器，因此不能声称当前提取器已经适配真实 BIT 手机页面。手机上没有语义表格、表头不同或登录跳转增加域名时，仍可能需要后续适配。

### 本步实际验证

先修正测试字符串中的 Kotlin 插值语法问题，保持测试业务边界要求不变。随后实际执行 `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug --offline`，BUILD SUCCESSFUL，退出码 0，约 18 秒。

| 测试组 | 测试数 | 失败 / 错误 / 跳过 |
| --- | --- | --- |
| BitPagePolicyTest | 6 | 0 / 0 / 0 |
| SnapshotValidatorTest | 12 | 0 / 0 / 0 |
| TimetableCaptureDecoderTest | 12 | 0 / 0 / 0 |

提取脚本执行 Node `--check` 通过；这只证明语法可解析，没有执行真实浏览器 DOM 测试。独立静态审查未发现阻断问题，也不能替代手机校方登录测试。

最终 Lint XML 无 Error/Fatal，7 条 Warning：6 条为固定依赖或工具版本存在更新的提示，1 条为既有 DataExtractionRules 备份/设备迁移策略提示。保留已构建验证的版本，备份规则待 Room 数据模型落地后确定；未新增 baseline 或抑制这些提示。启用 JavaScript 的单点标注说明校方站点需要 JS，并配合导航范围与无原生桥的限制。

apksigner verify 成功，v2 签名有效；aapt2 验证包名 com.lzx21.schedule、应用名“轻课表”、版本 0.2.0 和原启动入口。产物额外复制为 `C:\Users\lzx21\Documents\schedule\dist\LightTimetable-0.2.0-debug.apk`，11,180,486 字节，复制后 SHA-256 为 `0a06cf99b41f85550015bb22cc129df058761d1b24c4b0185bcf1faa072bbd5f`，与构建输出一致。dist 已忽略。

测试报告位于 app/build/reports/tests/testDebugUnitTest/index.html，Lint 报告位于 app/build/reports/lint-results-debug.html。本步没有执行 Android 仪器测试、真实校方登录、真实 DOM 读取或课程持久化测试。

## 手机读取成功与登录体验改进（2026-10-20）

用户已确认 0.2.0 在手机成功读取真实课表，另反馈校方网页登录出现输入字符倒序，并要求记住账号密码和处理偶发验证码。读取成功属于用户反馈，没有通过 adb 代测；倒序现象尚未在开发端复现。

0.2.1（versionCode 3）增加原生账号密码输入框，通过 TextFieldValue 保留光标和输入法组合状态，再以完整字符串写入校方登录表单。WebView 可见性仅在变化时设置。登录助手与课表提取分开，限定在精确 SSO 登录路径，继续使用网页原有表单处理；未使用用户提供的真实凭据进行开发端登录。

记住功能在当前手机使用 Android Keystore 的不可导出 AES-256 密钥和 AES-GCM 保存加密文件，支持清除；首次需在手机输入并勾选保存。文件放在 noBackupFilesDir，通过 AtomicFile 原子写入并限制大小。已显式配置云备份和设备迁移排除规则。真实凭据没有预置到源码或 APK，也未作为测试数据。

可识别的额外验证码使用手动输入弹窗，优先显示校方图像，必要时只绘制对应裁剪区域；图片或验证形式不支持时保留网页入口。验证码不保存，后台暂停检测，页面代次和取消操作避免旧回调弹窗。

### 0.2.1 实际验证

- 最终执行 `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug --offline` 成功，退出码 0。首次补充测试时有一处括号语法错误，修正后按相同业务要求重跑通过。
- 54 项 JVM 测试通过，失败、错误、跳过均为 0。URL 策略 7 项、快照校验 12 项、课表响应解码 12 项、登录输入 3 项、加密 4 项、登录协议 7 项、登录状态及异步切换 9 项。
- 使用 JSDOM 26.1.0 运行 12 项模拟网页测试，全部通过。覆盖原始字符顺序、特殊字符、原生 setter 与 input/change 事件、延迟启用按钮、页面/表单来源、验证码延迟提交、图片和画布不可读时的降级。布局及画布接口采用模拟，不等于真实 WebView 验证。
- 两个 assets JS 文件的 Node 语法检查均成功；Node 为 24.21.0。开发测试依赖由 tools/package-lock.json 锁定，安装未运行包脚本。
- Lint XML 为 0 Error/Fatal、9 Warning：8 项版本更新提示、1 项 Bitmap KTX 写法建议；未新增 baseline 或抑制项。既有 DataExtractionRules 提示已由明确备份规则解决。
- aapt2 验证应用名“轻课表”、包名 com.lzx21.schedule、版本 0.2.1（versionCode 3）、目标 API 36 与原启动入口；输出元数据保持最低 API 26。
- apksigner verify 成功，v2 签名有效。新旧 APK 证书 SHA-256 均为 `287a8ce53ff6bced83b62dca6dbc8dc0a869d857898a80035ea47225bd0f1c62`，支持覆盖安装。
- 已复制交付 `dist/LightTimetable-0.2.1-debug.apk`，大小 11,318,010 字节。复制后 SHA-256 与构建输出一致：`e15b5b69c13370172988de3e7f885df2282c6b93d2bcc460371b1251b581ab80`。

没有运行 Android 仪器测试、模拟器或真实手机登录。Android Keystore 集成、手机输入法和当前校方表单/验证码需要手机验证；不能据上述自动测试认定倒序已完成真机回归。未扩展正式课程解析与保存。

## 课程解析、本地保存与周课表（2026-10-21）

用户反馈 0.2.1 测试无问题并要求继续，随后提供一门数学分析课程的完整文字，确认同一课程的第 2 周和第 1、3—16 周分别由不同教师授课。用户同时要求周课表卡片只显示课程名称和教室位置，不显示多余字段。

本步版本 0.3.0（versionCode 4），增加纯 Kotlin 的课程和周次解析、预览与核对、Room 本地保存及周课表。按明确的星期和节次文本安排课程，不根据单元格位置猜测坐标；保留教师、教室和时长的分段变化。同一课程按代码和教学班区分，重复文本去重。

### 依赖和数据库

- 增加 KSP 2.3.6、Room runtime/ktx/compiler 2.8.3、Robolectric 4.16.1 与 androidx.test:core 1.7.0，保留现有 Kotlin 2.2.10、Gradle 和 AGP 组合，实际构建通过。
- 首次 KSP 编译器依赖下载停滞，停止本次构建后定位为 `symbol-processing-aa-embeddable-2.3.6.jar`。通过 Maven Central 官方地址断点续传完成，83,097,759 字节，SHA-256 与官方值 `7caea2d426680a6a77007bca60d40ea1c9218f3db6ae9d16c54f0ffefc4e1b5b` 一致；缓存后继续正常 Gradle 解析。
- 仅在构建进程中指定现有代理，并对 Maven Central 使用本次直连参数；没有修改系统网络设置或关闭 TLS 验证。Robolectric SDK 解析使用官方 Maven Central，并仅继承调用方传入的网络参数。
- 首次联网的完整构建、测试和 Lint 成功，耗时 5 分 45 秒；主要包含新库和测试运行时准备。卡片间距调整后的最终离线完整检查成功，36 秒，退出码 0。
- Room schema 1 已导出到 `app/schemas/com.lzx21.schedule.data.TimetableDatabase/1.json`。表为 courses、meetings 和 import_batches；外键级联、来源及学期范围、原文批次和修订号均由实际生成代码实现。未配置破坏性迁移。

### 实际检查

92 项 JVM 测试全部通过，失败、错误、跳过均为 0：

| 测试组 | 项数 |
| --- | --- |
| RoomTimetableRepositoryTest | 6 |
| BitCourseParserTest | 10 |
| WeekPatternParserTest | 6 |
| BitAcademicCalendarTest | 5 |
| TimetableLayoutTest | 3 |
| BitImportViewModelTest | 5 |
| TimetableViewModelTest | 3 |
| 原有 URL、快照、登录和协议测试 | 54 |

Room 测试在 Robolectric API 28 环境执行真实 Room DAO/SQLite 代码，包含 SQL 写入失败发生在删除旧课程之后时，整个事务仍能回滚的用例；也验证重复导入、不同来源/学期保留、旧修订号拒绝、空结果拒绝及原文保留。解析测试使用替代教师名称，没有将真实登录凭据作为样例。

12 项 JSDOM 登录测试与两个 JS 语法检查全部通过。Lint 报告为 0 Error/Fatal、13 Warning：12 项固定版本存在更新的提示、1 项 Bitmap KTX 写法建议；没有新增 baseline 或抑制项。

aapt2 验证包名 com.lzx21.schedule、版本 0.3.0 / versionCode 4、minSdk 26、targetSdk 36 和原启动入口。apksigner 验证 v2 签名有效，与 0.2.1 的证书 SHA-256 一致，支持覆盖安装。

已交付 `dist/LightTimetable-0.3.0-debug.apk`，11,697,522 字节。复制后 SHA-256 与构建输出一致：`a1cb48f8c57cb8953f29edee3c8042dd8d6d77c8f2b5ef70b6979f7c7412930b`。

未运行本版的 Android 仪器测试、模拟器或真实手机界面。未排课程及调课侧栏没有进入当前读取；个人日程、课程手动编辑和提醒尚未实现。

## 一屏周课表与压缩时段显示（2026-10-21）

用户确认 0.3.0 测试没有问题，要求减小列宽与行高、去除横纵向滚动、折叠非上课/早晚时间、将标签与时刻分列、每个时刻对齐横线，并简写卡片中的校区信息。本步版本为 0.3.1（versionCode 5）。

新增纯展示用 CompactTimetableAxis，从学校时段配置生成 17 行和 18 条边界。课程位置使用其首末节次对应的行；原始日期、开始结束时间、数据库及 schema 版本保持原定义。课间和午休不占行，边界上不同时间按“下课/上课”显示，重复时间只显示一次。

周课表按可用宽高等分七天和保留行，不使用滚动容器。时刻使用实际文字 FirstBaseline 对齐横线，标签列独立。卡片字号适应受限空间，点击保留详情；显示地点仅移除开头“良乡校区”，完整地点仍用于详情及存储。

### 实际验证

- 增加 5 项 CompactTimetableAxisTest：保留时段、折叠边界、相同时刻去重、跨节行范围、保守地点简写。
- 增加 4 项 Compose/Robolectric API 28 布局测试，在 320×480、360×600、411×740（字体缩放 1.3）及 640×280 dp 的课表可用区域运行真实 Compose 测量和布局。
- 布局测试检查七天、全部 17 行及首末时刻均可见且不越界，无滚动语义；每个时间文字基线对应行边界，跨节课程首末行正确，卡片地点简写且仍可点击。
- 初次检查发现较大字体和横屏下课程底边约 2 像素偏差。改为横线、标签、时刻和课程块共用取整后的像素边界后，在同样的断言要求下全部通过，没有放宽预期来绕过问题。
- 最终执行 `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug --offline` 成功，40 秒，退出码 0。101 项 JVM 测试通过，失败、错误、跳过均为 0，包含既有 92 项回归测试。
- Lint 0 Error/Fatal、13 Warning：12 项版本更新、1 项 Bitmap KTX 建议；无新增抑制或 baseline。本步未修改 JS，未重复运行既有 12 项 JSDOM 测试。
- 界面测试依赖仅用于 JVM 测试，使用测试内的 ActivityController，不向交付应用添加测试 Activity。没有运行本版真实手机或 Android 仪器测试，尚需手机核对字号与阅读效果。

aapt2 确认包名 com.lzx21.schedule、版本 0.3.1 / versionCode 5、最低 API 26、目标 API 36。apksigner 验证 v2 签名有效，证书与 0.3.0 一致，支持覆盖安装。

已复制并校验 `dist/LightTimetable-0.3.1-debug.apk`，11,720,624 字节，SHA-256 与构建输出相同：`eadfe6dc6189c8e8edd061f1b93adfccabaf623646399b0bfee80277a2c225a3`。

## 交界时刻在横线上下分列（2026-10-21）

用户确认 0.3.1 测试没有问题，建议相近的下课和上课时间分别位于同一条横线的两侧。本步为 0.3.2（versionCode 6），下课时刻在上、下一段上课时刻在下，两侧各留 1 dp；相同时刻居中显示一次。首末时刻在课表边界内侧，每个标签最多占半行高度，继续共用取整后的行边界。

### 实际验证

- 增补原有 4 项 Compose 布局测试，覆盖 320×480、360×600、411×740（字体缩放 1.3）和 640×280 dp。保留整周可见、无滚动、课程边界、地点及点击测试，增加时刻上下位置、相邻标签无重叠及完整文字无裁切检查。
- 初次文字检查遇到 Robolectric 默认图形模式使用占位字体度量的问题：不同字号都返回固定行高，不能据此判断真实文字裁切。改用已有依赖提供的原生图形/文字测量模式后，在同样的无裁切断言下全部通过，没有放宽业务要求。
- 最终离线执行 `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug` 成功，23 秒，退出码 0。101 项 JVM 测试通过，失败、错误、跳过均为 0。
- Lint 0 Error/Fatal、13 Warning：12 项版本更新提示、1 项 Bitmap KTX 建议。没有增加抑制项、baseline 或运行时依赖；未修改学校作息、数据库及登录脚本。
- aapt2 确认包名 com.lzx21.schedule、版本 0.3.2 / versionCode 6、最低 API 26、目标 API 36。apksigner 验证 v2 签名有效，证书 SHA-256 与旧版相同，支持覆盖安装。
- 已复制交付 `dist/LightTimetable-0.3.2-debug.apk`，11,658,994 字节；复制后 SHA-256 与构建输出一致：`2c483f5050a93b098e49cf6323042a9483a8d82f670e9dc0eccea377f2a413eb`。

没有运行本版真实手机、模拟器或 Android 仪器测试，本步未修改 JS，未重复运行此前已通过的 12 项 JSDOM 测试。

## 快捷个人日程与数据库升级（2026-10-21）

用户要求继续，本步为 0.4.0（versionCode 7）。新增空白格添加日程、真实起点与默认时长、小时/分钟双列滚轮、结束联动、地点、修改/删除、冲突确认及本周日程列表。保留紧凑周课表及边界上下时刻，学校课程重新导入不删除个人日程。未推进提醒、课程手动编辑或重复日程。

日程结束由开始加分钟时长派生，保存前在 Room 事务中检查最新课程和完整重叠日程，确认清单变化时再次提示。日程按午夜切分后投影到显示轴；被压缩的时段不增加行，其完整安排可在顶部列表中查看。起点暂时保持创建时所点时段，时长范围为 1—1439 分钟。

### 结构和迁移

- 复用 Room 2.8.3、KSP、Compose 和协程，不增加运行时依赖。增加个人日程实体/DAO/仓库、纯 Kotlin 日程规则及编辑 ViewModel。共用原有冲突列位算法与学校配置，清理旧的课程专用布局入口。
- Schema 2 经 KSP 导出，Migration(1, 2) 只增加 personal_events 表和 startMinute 索引。新表独立于学校课程外键，开始按 Asia/Shanghai 转为 epoch 分钟；查询结束由开始加时长计算。没有使用破坏性重建。
- 文件迁移测试读取实际导出的 schema 1 建库，插入课程、排课和导入修订号 7，升级后验证全部保留，再保存日程、关闭重开并核对课程及日程。默认测试临时目录的文件数据库出现无法打开错误，改在受控的 `app/build/migration-databases` 路径执行原生 SQLite 检查；应用实际数据库位置不变。
- 早期弹窗测试发现窗口和内容宽度反复调整。最终滚轮统一使用 Compose LazyColumn 及居中吸附，编辑弹窗显式约束宽度；原生图形模式下相同的滚动和结果断言通过，没有放宽业务要求。测试主题与应用主题一致。

### 最终验证

新增 22 项并保留原有 101 项，合计 123 项 JVM 测试通过，失败、错误、跳过均为 0：

| 新增或扩展范围 | 结果 |
| --- | --- |
| 日程规则 4 项 | 时长与有效性、午夜、半开区间、跨周课程、折叠午休 |
| 日程数据库 6 项 | 新增/编辑/删除、旧修订拒绝、无效输入、当前冲突确认、跨日范围、重导入保留及 SQL 回滚 |
| 文件迁移 1 项 | 真实 schema 1→2、旧课程和修订号保留、重开后数据保留 |
| 日程编辑状态 5 项 | 各时段默认值、滚轮计算、确认失效、忙碌保护、保存失败和删除 |
| 日程投影 3 项 | 部分行、折叠间隔、午夜分列、课程和日程共用列位 |
| 首页状态新增 1 项 | 周边界范围与读取错误恢复 |
| Compose 新增 2 项并扩展原有 4 项 | 无导入时添加；弹窗实际滚动两列并验证 21:15+1:20=22:35；四种尺寸/字体中日程位置、点击和空白格真实起点 |

- 最终单次执行 `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug --offline` 成功，23 秒，退出码 0。期间曾重叠启动测试，产生中间报告文件冲突，随后已结束旧进程并串行重跑；最终报告来自完整通过的会话。
- Lint 最终为 0 Error/Fatal、13 Warning（12 项版本更新、1 项 Bitmap KTX 建议）。移除日程入口替换后不再使用的两条字符串；未增加 baseline 或抑制项。
- aapt2 确认应用名“轻课表”、包名 com.lzx21.schedule、版本 0.4.0 / versionCode 7、最低 API 26、目标 API 36。apksigner 验证 v2 签名有效，证书 SHA-256 与旧版相同，支持覆盖安装。
- 交付 `dist/LightTimetable-0.4.0-debug.apk`，11,799,271 字节。复制后 SHA-256 与构建输出一致：`becac4120eb08c1e829e677a61bf777765651ae1f0d0afc6f13650ec9ba2761c`。

本步没有运行真实手机、模拟器或 Android 仪器测试；未修改 JS，未重复运行此前已通过的 12 项 JSDOM 测试。弹窗输入、触摸滚动、实际手机数据库升级及离线重开仍需用户确认。

## 周次修正、设置、预设及定时更新（2026-10-21）

用户确认0.4.0测试通过，要求把10.19—10.25改为第5周、可设置学期和周次起点、可编辑日程主题、可自定义课表更新间隔。本步0.5.0（versionCode 8），默认第1周周一修正为2026-09-21，取代此前第8周基准。

### 实现与边界

- Schema 3新增 app_settings 与 refresh_status，Migration(2,3)不改动旧课程/日程表，同时保留1→2。活动设置统一提供学期和起点；原始周次不重编号，既有个人日程日期不移动，换学期的课程身份和来源隔离。当前保存一组活动学期配置，切换学期需同时核对起点。
- 设置草稿有修订号及事务保护，可配置年份、第一/第二学期、对齐周一的起点、每行一个主题和更新间隔。默认主题“写作业、开会、自习、运动”，最多12个、每个20字，可清空关闭；点选只带入新日程标题。
- JobScheduler按联网条件择机执行唯一周期任务，0关闭、15—43200分钟启用，默认关闭。保存、启动、重启及应用更新协调任务；不增加运行时库。设置可“现在检查”，查看最近尝试/成功与实际结果。本步只有应用内提示，没有新增系统通知或上课提醒。
- 短期 WebView复用校方会话与既有导航/读取/解码，固定入口不含票据，45秒超时，完成/取消销毁；不在后台使用密码或处理验证码，不保存动态URL。学期标签只从可见语义标题与当前选项读取，最多40条、每条160字符；隐藏选项、表单输入值及正文不读取。
- 自动更新不重写无变化结果。只有保留全部旧课程/排课、格式无问题、无冲突且页面学期唯一匹配时才自动保存；减少、移动、学期未知、首次未确认或异常要求手动预览并保留旧数据。检查互斥，设置改变丢弃旧结果；手动确认保存成功后更新状态，消除旧登录提示。

### 测试环境问题与修复

初次全量测试在 Robolectric 原生 SQLite 语句析构时发生 Windows JNI访问异常，随后混用图形模式的工作进程出现 RenderNode原生方法注册失败。改为每个测试类独立工作进程、最多2个并行；文件迁移使用实际SQLite/Room的legacy引擎，图形测试保留native模式。没有改动测试的业务要求或抑制失败。崩溃日志按生成物忽略，最终报告来自成功的完整会话。

复查还发现“本周”按钮仍使用默认起点，已改为当前设置，新增自定义起点下往返导航测试；修改主题预设不会重置正在浏览的周次。所有消费方保留同一份学期配置。

### 最终实际验证

- 最终离线执行 `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug` 成功，48秒，退出码0。150项 JVM测试，0失败、错误或跳过；比0.4.0增加27项。
- 数据库19项：课程6、日程6、设置5、文件迁移2；覆盖真实导出schema 1/2建库升级到3、旧课程/周次/日程/修订号保留、重开、设置事务回滚、学期隔离及旧结果保护。
- 新增/扩展测试覆盖默认第5周、自定义“本周”、预设校验、任务周期/联网/持久化/替换/取消、检查互斥及取消、登录/失败/未知格式、课程变化和页面学期保护、手动导入清除旧提示。7项Compose测试保留四种区域/字体布局、无导入入口，并验证滚轮/主题和设置页面交互。
- 15项JSDOM测试全部通过：既有登录12项、新增学期标签3项，覆盖当前选项、隐藏元素、输入/正文排除与上限；三个资产脚本 `node --check` 成功。布局/画布模拟不等于手机WebView测试，更新协调单元测试使用模拟页面结果。
- Lint最终0 Error/Fatal、8 Warning：7项版本更新、1项Bitmap KTX建议；未增加baseline或抑制项。测试中API28 JobInfo旧网络类型查询另有编译弃用提示，不影响验证的网络条件要求。
- aapt2确认“轻课表”、com.lzx21.schedule、0.5.0 / versionCode 8、minSdk26、targetSdk36。apksigner验证v2有效，证书SHA-256与旧版一致，支持覆盖安装。
- 已复制校验 `dist/LightTimetable-0.5.0-debug.apk`，11,902,467字节，SHA-256与构建输出相同：`74187d070a24cc5545e7b93e2c254add5c09a9f50d0f9be12144d8085bfc521f`。

没有运行真实手机、模拟器或Android仪器测试；未用真实凭据进行自动登录。后台真实页面加载/学期标签、现有会话有效期、验证码恢复、系统省电/重启后的实际执行需要手机验证。手机强行停止应用后系统任务可能需重新打开应用才恢复，不能由JobInfo配置测试推断已在设备后台成功更新。

## 今天与当前时间块高亮（2026-10-21）

用户确认0.5.0成功，要求高亮目前所在的一天和时间块。本步0.5.1（versionCode 9）。

- 今天表头加深，整列加浅色底；当前格及左侧节次/早晚标签强调。描边绘制在卡片上方，沿用共享像素边界，没有增加行高、列宽或滚动。
- 高亮按学校时区和真实可见日期映射，开始包含、结束不包含。课间与午休标在折叠边界，07:00前和23:00及之后只标今天；其他周不显示，也不主动跳周。
- 前台RESUMED收集系统分钟、日期、校时和时区广播；开始收集立即取时，暂停注销，返回刷新。固定Asia/Shanghai，无后台计时、闹钟、依赖或权限变化；数据库schema 3不变。

### 自动检查与修正

5项纯逻辑测试覆盖所有17个时段起止、所有折叠休息区间、午夜/周边界和显示范围外。2项平台测试覆盖广播刷新、设备时区与学校时区区别、重复抑制、取消及重新订阅。原有四种尺寸/字体课表测试增加高亮边界和卡片上方实际像素检查，点击改用触摸注入；新增2项Compose测试验证深色日程/空白格触摸、休息标记、日期和周切换、系统分钟及真实Activity暂停/恢复、接收器清理。

初次测试的ContextCompat接收器注册依赖测试清单未提供的合成权限，已改用平台API：Android 13及以上显式不导出，旧系统只接收受保护的系统广播。API28测试的PixelCopy截屏超时，改为在同样native图形模式下绘制真实Compose根View到Bitmap，并检查同一描边像素颜色；没有删减视觉要求。修正后14项定向检查通过，再执行全量检查。

- 最终离线执行 `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug` 成功，59秒、退出码0。159项JVM测试，0失败、错误或跳过；包括9项Compose测试。未修改或重复运行JS检查。
- Lint 0 Error/Fatal、8 Warning：7项版本更新和1项既有Bitmap KTX建议，没有增加baseline或抑制项。
- aapt2确认轻课表、com.lzx21.schedule、0.5.1 / versionCode 9、minSdk26、targetSdk36；apksigner验证v2签名有效，证书SHA-256与旧版一致：`287a8ce53ff6bced83b62dca6dbc8dc0a869d857898a80035ea47225bd0f1c62`。
- 已复制并校验 `dist/LightTimetable-0.5.1-debug.apk`，11,822,963字节，SHA-256与构建输出一致：`821f99a8e9165d8fa01f5dde177ca0b2825e8dd57093c1c97c4a3e1d4d2e2a23`。

没有运行真实手机、模拟器或Android仪器测试；Robolectric的View绘制和广播测试不等于设备显示与系统实际投递验证。

## 上课提醒与左右滑动切周（2026-10-21）

用户确认0.5.1通过，指定默认提前30分钟提醒并增加左右滑动切周。本步0.6.0（versionCode 10）。

### 实现与边界

- AppSettings默认启用提醒、提前30分钟，可设1—1440分钟或关闭；schema 4只新增设置表的两列及对应默认值。完整迁移链1→2→3→4，不删除旧课程/日程/设置/状态。
- 领域提醒规则复用课程实例及学校时区，不依赖正在浏览的周；整段连堂课提醒一次。事务快照读取设置和排课，协调器串行核对，AlarmManager只保留唯一下一批，先安排后续再发送当前通知。相同时刻课程分别通知；重新导入/改期/关闭会清理失效计划与通知。
- Android 12+按SCHEDULE_EXACT_ALARM能力选择精确或可延迟提醒，Android 13+运行时POST_NOTIFICATIONS，并检查应用/频道开关。通知含课程、时间、教室和独立详情链接；已变化的排课不打开旧详情。设置有真实能力/下一时间/失败状态、权限入口、测试通知和重试；无新库或后台轮询。
- 非导出Receiver接收闹钟、开机/包更新、校时/时区和精确授权事件，异步读取上限8秒；回来前台再次复核。不补发过去提醒时刻，已开始课程不发。强行停止或撤销权限可能清除系统闹钟，需要重新打开；真实系统省电和送达仍需手机验证。
- 主页横向拖动超过48dp且横向占优时，松手切换一周。左滑下一周、右滑上一周，短拖/取消/纵向不切换，读取中及1/60周边界受保护，保留按钮、点击和无滚动布局。

### 实际验证

首次编译安装包成功。定向测试中两处情景设置需修正：连续每周上课时，移动起点后另一个合法周仍可能落在旧日期，因此改为明确单周排课验证“已移动”的情况；切周后旧日期卡片正确消失，点击回归改为滑回该周再点击。保留拒绝旧投递、手势不误触及点击详情的断言，没有改动真实业务要求。

代码复查发现通知进入课程详情与手动点击各有弹窗状态，可能叠出两个详情。已改为主页唯一selected状态接收并消费通知请求；新增Compose回归验证替换原详情、只消费一次、关闭后不重开，再完整重跑构建/测试/Lint。

- 最终单次离线执行 `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug` 成功，69秒、退出码0。182项JVM测试，0失败、错误或跳过；新增23项并扩展既有检查。
- 新增5项提醒规则、6项协调器、3项安卓闹钟/通知、4项实际触摸手势、1项通知详情替换、1项设置交互、1项设置ViewModel、1项事务数据源及1项schema 3迁移测试。数据库共21项，Compose共15项；原有布局、高亮、导入、日程和定时更新回归保留。
- 文件迁移读取真实导出的schema 1/2/3建库到4，核对课程、原始周次、日程、主题、更新间隔/状态、修订号、30分钟默认及更改提醒后重开保留。通知测试核对内容、频道、不可变闹钟、替换/取消、稳定通知身份、最新详情定位及过期清理；权限受限状态通过替换平台能力测试。
- Lint 0 Error/Fatal、10 Warning：7项版本更新、3项KTX写法（新增2项Uri.toUri建议），未增加baseline或抑制项。Robolectric旧闹钟字段/旧网络字段有测试编译弃用提示。JS未修改或重复运行。
- aapt2确认轻课表、com.lzx21.schedule、0.6.0 / versionCode 10、minSdk26、targetSdk36及新增的通知/精确闹钟权限。apksigner验证v2有效，证书SHA-256与旧版相同：`287a8ce53ff6bced83b62dca6dbc8dc0a869d857898a80035ea47225bd0f1c62`。
- 已复制校验 `dist/LightTimetable-0.6.0-debug.apk`，11,891,104字节，SHA-256与构建输出相同：`6a7ab2c63e1ec5172505801fec5c8516e2d41d58e11fec06032d3f7c3ea662c9`。

没有运行真实手机、模拟器或Android仪器测试。API28 Robolectric平台对象与模拟时钟测试不能确认Android 12/13+真实授权弹窗、休眠/后台实际送达、重启后系统投递或厂商省电行为。

## 个人日程改期与开始时刻（2026-10-21）

用户反馈0.6.0测试成功，不需要学校课程手动增删改并要求继续。该功能已从后续计划移除；本步0.7.0（versionCode 11）补充个人日程日期/开始时刻调整，保持单步交付。

- EventStartDialog局部草稿，平台日历选日期、复用小时/分钟滚轮选时刻；确认返回表单，取消不改原值，仍需点保存。选择范围由当前学期与既有可浏览周边界派生，保留已有前一日延续日期。
- EventRules统一分钟精度/年份校验；ViewModel保留时长、身份和修订号，结束派生，真实修改清空旧冲突，同值不清空。复用既有Room保存事务在新日期核对学校与个人日程，不复制冲突逻辑。
- 成功写入后调用主页既有日期导航，失败或冲突不跳转；同周不重置读取。数据库仍为schema 4，无迁移、依赖、权限或校方导入/提醒变更。

### 实际验证

- 单次完整离线执行 `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug` 成功，67秒、退出码0。190项JVM测试，0失败、错误或跳过；新增8项并扩展既有规则与忙碌测试。
- 新增3项编辑状态测试：保留身份/修订/时长、跨午夜结束及非法精度拒绝，同值保留冲突/改期重新核对，失败保留草稿与写入成功才导航；新增1项首页测试核对活动校历、同周无重置和边界保护。
- 新增1项实际Room测试：移到下周时新课程/日程冲突都被检查，确认前旧周数据保持，确认后移入新周并增加修订号，旧副本拒绝；数据库合计22项，原迁移/重开/回滚检查保留。
- 新增3项Compose测试：操作真实DatePicker日期及双轮，确认才改草稿、结束跨午夜，取消/忙碌，横屏与前一日延续日期；Compose合计18项，原时长滚轮、课表布局/高亮/滑动、通知入口等回归保留。
- Lint 0 Error/Fatal、10项既有Warning（7项版本、3项KTX），没有新增抑制或baseline。未修改或重复运行JS。
- aapt2确认轻课表、com.lzx21.schedule、0.7.0 / versionCode 11、minSdk26、targetSdk36；apksigner验证v2有效，证书SHA-256与旧版一致：`287a8ce53ff6bced83b62dca6dbc8dc0a869d857898a80035ea47225bd0f1c62`。
- 已复制校验 `dist/LightTimetable-0.7.0-debug.apk`，11,889,474字节，SHA-256与构建输出相同：`0be62a1740ab815886005c278de3a8f01ef00a67e2c9dfc81dc242bb56ed239d`。

未运行真实手机、模拟器或Android仪器测试；用户对0.6.0的成功反馈仅按原文记录，没有扩展认定所有省电/重启或权限场景均已验证。0.7.0日历样式、双轮触摸、取消和跨周保存需手机核对。

## 登录后自动获取课表（2026-10-21）

用户确认0.7.0测试通过，并提供门户截图：登录后到桌面式页面，向右露出搜索区、点击后从最近使用选择“我的课表（本研）”。本步0.8.0 / versionCode 12实现该流程并自动进入读取预览。

### 实现与核对

- 只读获取公开门户HTML、amp.min.js及indexShell.html，确认搜索/服务卡/详情选择器、同步window.open及reportFrame；没有使用真实账号、会话票据或保存登录后的页面。研究临时文件在app/build/portal-research内，不进入安装包。
- BitPortalAutomation独立管理750毫秒推进、80次预算、登录等待、生命周期暂停、取消与一次性成功；bit-portal-navigation.js使用真实滚动和官方点击，最近使用未命中时固定搜索。临时捕获特定官方点击内的新窗口参数，立即恢复window.open，经原生策略复核后在当前WebView打开。SSL及原提取路径限制保留。
- 连续三次相同快照后才展示预览，行变化/失败/暂停清空稳定计数。预览和保存确认沿用原流程，返回网页不自动重复；手动接管、显式重试及刷新入口保留。后台检查删除重复轮询，复用同一控制器，仍有45秒总上限并在登录过期时退出。
- 修复后台读取创建过程中同步结束可能遗漏销毁的情况：创建返回后再次检查结束状态并清理。数据库仍为schema 4，无新库、权限、凭据行为或提醒规则变化。

### 实际验证

- 先执行导航控制器/网址策略定向测试和安装包构建，44秒成功；补充表格稳定读取与回归测试后，完整离线执行 `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug`，62秒、退出码0。
- 最终203项JVM测试，0失败、错误或跳过；新增12项导航控制器和1项门户范围测试。原18项Compose、22项Room/SQLite及迁移测试保留。测试驱动模拟网页结果，不把它认定为手机WebView端到端通过。
- 27项JSDOM测试全部通过（12项新增门户导航，原12项登录及3项学期标签保留），4个JS资产语法检查通过。覆盖晚到DOM、搜索只触发一次、匹配标题/隐藏/歧义、官方详情、权限状态、新窗口限制和壳页目标。布局/滚动由JSDOM桩模拟，未运行登录后的校方页面。
- Lint 0 Error/Fatal，10项既有Warning（7项版本、3项KTX）；没有新baseline或抑制。SDK XML版本及JBR native-access工具链提示不影响本次构建。
- aapt2确认com.lzx21.schedule、0.8.0 / 12、minSdk26、targetSdk36。apksigner在明确设置JAVA_HOME后验证v2有效，证书SHA-256仍为 `287a8ce53ff6bced83b62dca6dbc8dc0a869d857898a80035ea47225bd0f1c62`。
- 已复制并核对构建输出与 `dist/LightTimetable-0.8.0-debug.apk`，11,931,047字节，SHA-256 `a0f58a5380321360b5dc05d7fdbbfa3c622137517fdc1fd4045ba268666b328c`。

未运行手机、模拟器或安卓仪器测试。连续快照一致不能证明全部课程或调课信息完整；未排课程和调课侧栏仍不读取。

## 轻课名称、文案与新图标（2026-10-22）

用户授权落实上一轮优化方案，并指定应用由“轻课表”改为“轻课”、重新设计简洁优雅的图标。本步0.9.0 / versionCode 13，包名com.lzx21.schedule不变。

### 实现与验证

- 文案精简与统一、设置首个错误定位、反馈分色、跨午夜“次日”与跨年年份已接入；固定内容集中为213条字符串资源。校验错误来自原领域规则，isValid共用同一入口，不放宽保存边界。原通用登录输入错误移除，改为账号/密码/长度/字符/验证码分别提示。
- 图标以深绿色底、浅色双页书形及柔和课表标记构成。独立单色层使用透明镂空书脊、文字线和标记。Robolectric API28 native图形实际绘制圆角、圆形与模拟主题色预览，检查关键镂空alpha；预览在docs/assets下，不打包进应用。该预览不代表真实Android 13主题启动器验证。
- 先编译安装包成功，再完整执行构建/测试/Lint，214项测试通过；清理新增的两个Modifier参数写法提示、旧通用输入错误和未使用导入后，再完整离线执行 `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug`，2分13秒、退出码0。
- 最终214项JVM测试，0失败、错误或跳过；比0.8.0增加11项。包括3项显示时间边界、1项设置领域错误顺序、1项验证码边界、1项日程输入反馈、2项设置状态、2项Compose设置字段定位/反馈和1项原生品牌图形检查。Compose合计20项，Room/SQLite仍22项；原有导航、预览不自动保存、课程/日程冲突、提醒和迁移测试保留。
- 设置反馈测试在明暗主题验证实际文本布局颜色与背景对比度至少4.5:1、成功与失败区分。原UI测试只更新已更改的按钮名称和次日标记，保留日期选择、滚轮、取消、忙碌、保存和数据保护断言。
- Lint 0 Error/Fatal、7项Warning：4项版本建议、3项既有KTX写法。没有新增抑制或baseline；SDK XML和JBR native-access提示仍属于工具链。213条资源名称无重复，原文案17处动态占位符全部保持；应用源码未残留旧显示名。JS资产未修改，未重复执行已有27项DOM和4个语法检查。
- aapt2确认应用标签“轻课”、com.lzx21.schedule、0.9.0 / 13、minSdk26、targetSdk36。apksigner验证v2有效，证书SHA-256与旧版相同：`287a8ce53ff6bced83b62dca6dbc8dc0a869d857898a80035ea47225bd0f1c62`。
- 已复制核对构建输出与 `dist/Qingke-0.9.0-debug.apk`，12,541,599字节，SHA-256 `a90e6963a9bb91c07b8cc284ccbc622b183de93d515601855b8e5c4c6d3e24c7`。数据库schema 4，无新库、权限或账号操作。

没有运行手机、模拟器或安卓仪器测试。真实图标裁切/主题着色、文字换行和校方自动导航仍需手机核对；没有使用真实登录信息代测。

## 首个正式版1.0.0（2026-10-22）

用户反馈0.9.0测试成功并要求制作正式版。本步保持已验收业务功能，只调整版本及正式构建/签名交付流程；没有进行商店上传。

### 构建与签名

- versionName 1.0.0、versionCode 14，包名com.lzx21.schedule。release显式关闭debuggable和JNI调试，不启用混淆或资源裁剪，排除debug专用工具依赖；schema 4及权限、业务源码和4个JS资产不变。
- 新建独立RSA3072/SHA256withRSA正式签名，随机口令保护PKCS12文件，口令仅在本机忽略的.signing/signing.json及签名工具临时环境中使用，没有放入命令行明文参数、源码或APK。
- apksigner建立原预览证书→正式证书的签名历史。原证书SHA-256为 `287a8ce53ff6bced83b62dca6dbc8dc0a869d857898a80035ea47225bd0f1c62`；正式证书为 `946966b280cf5a3c328552fd84f469bae6c3cf234cf2daa599216ee988be6cbb`。API26—27验证旧证书v2，API28—36验证新证书v3；两代证书的installed-data及auth能力均为true、rollback为false。
- tools/build-release.ps1串行执行正式构建、测试、Lint、私密文件排除、脚本哈希、64位ELF对齐、签名、升级链及分平台核验、ZIP对齐与复制哈希，再生成私有签名备份。源码忽略.signing与常见密钥扩展名；备份在.signing/qingke-signing-backup.zip，包含口令配置，须由用户私下另存，不随APK公开。

### 实际验证

- 首次任务发现当前AGP默认不创建release单元测试任务，尚未执行构建；通过正式hostTests builder显式启用后，运行 `:app:assembleRelease :app:testReleaseUnitTest :app:lintRelease`，3分9秒、退出码0。没有改测试要求、跳过测试或把debug结果冒充release结果。
- 214项release JVM测试，0失败、错误或跳过，包括20项Compose、22项数据库；完整运行原业务、布局、导入、提醒、设置、日程、迁移和矢量检查。Release Lint 0 Error/Fatal，3项既有UseKtx建议，无新增baseline或抑制。
- SDK XML版本、JBR native-access和Robolectric弃用字段仍有工具提示。预编译libandroidx.graphics.path.so未自动strip，原样保留；已实际检查arm64-v8a和x86_64的所有LOAD段对齐均为16384，ZIP对齐检查同样通过，不等同于真实16KB设备运行验证。
- 已核验4个打包JS文件与源码SHA-256一致，APK没有密钥、密码配置或.signing文件。元数据只有ui-tooling-preview，debug专用ui-tooling未进入正式包。
- aapt2确认轻课、1.0.0 / 14、minSdk26、targetSdk36；manifest未启用debuggable，allowBackup=false、usesCleartextTraffic=false保持。apksigner两组平台验证、签名历史能力及ZIP/16KB对齐全部通过。
- 完成APK后扩充可复用的资产/对齐/升级能力校验和私有备份步骤，使用`-SkipBuild`重新验证并签名，结果通过，输出哈希保持相同；这一步未重跑业务测试。JS内容没有变更，未重复执行已有27项DOM/4个语法检查。
- 最终 `dist/Qingke-1.0.0.apk`，8,062,912字节，SHA-256 `1de5c6afd706712c6e9df827b915ad9c5f782f93f9fbf315cac9fe422d80b986`；相邻.apk.sha256记录同一值。构建签名产物与交付副本哈希一致。

用户0.9.0验收仅按原反馈记录。本机没有运行1.0.0手机/模拟器安装或安卓仪器测试；签名与能力离线验证支持兼容升级，但真实设备数据、厂商系统及提醒投递仍需安装后确认。不会为升级自动卸载或清除数据。

## 下一步

覆盖安装轻课1.2.0，验证自动登录/获取/保存及占用时只通知、不补响；本步到此等待手机反馈。
## 1.1.0提醒修复实际检查（2026-10-31）

先执行提醒/设置/迁移定向测试；新增服务测试有一次Kotlin测试返回类型编译错误，修正后定向检查通过。最后完整执行`tools/build-release.ps1 -Offline`，1分27秒完成Gradle阶段，随后签名及交付验证通过。

- 42个测试类，234项release JVM测试，全部通过，0失败、错误、跳过；比1.0.0新增20项。Room/SQLite共26项，schema 1—4→5以及重开数据保留通过。
- 新覆盖：个人日程10分钟及跨日/同时事项、独立设置、持久停止/进程恢复去重、删除/改期失效、短暂迟到界限、已响铃持续到手动停止、失败保留后续闹钟、开机恢复及30秒真实调度票据。
- Robolectric验证MediaPlayer使用USAGE_ALARM、循环且不重复实例、释放及解码失败重试；服务检查恢复、持久停止及错误通知。该模拟不产生实际手机声音，不能等同于扬声器输出、Android 16后台启动或vivo锁屏通过。
- UI检查默认30/10、可独立调整、通知入口、延迟测试和停止操作、日程提前量错误定位。API28 Robolectric与API36编译/Lint检查均通过，未运行Android仪器测试。
- Release Lint 0错误，1项既有CaptchaImage KTX建议；清理此次涉及文件的toUri提示，未增加baseline或抑制。SDK XML、JBR native-access等工具链提示仍存在。
- 4个校方JS内容不变，打包哈希一致。签名/私密文件排除、v2/v3平台验证、安装数据继承、64位ELF和ZIP对齐通过，沿用原签名及历史。
- 交付`dist/Qingke-1.1.0.apk`，8,280,056字节，SHA-256 `3bceb02fd5e00e92a3dffb1de0fc604ce71a8d0abcc1e5a3383b0dc261a6642b`。未读取或记录真实学校凭据，未连接学校账号。
- 按用户要求先核实best-of-BITs及BIT101 Android当前文档和近期维护动态，详见[资料记录](REMINDER-REFERENCES.md)。

## 1.2.0实际检查（2026-11-02）

- 保持原学校认证协议，用户明确澄清登录正常；正常同步改为隐藏会话，前台验证码/账号仍复用原生UI。没有使用真实学校账号或读取手机登录凭据进行代测。
- 完整运行发布脚本，Gradle阶段1分19秒、退出码0；43类244项JVM测试，0失败/错误/跳过。新增10项覆盖首次/变动自动保存、自动失败与冷却、课程/日程占用半开边界、关闭提醒仍占用、自身排除、跨日、静默状态、无声频道及通知关闭不重发。
- 最后仅修改首页和设置的3处说明，实际执行assembleRelease及lintRelease，26秒、退出码0；业务字节码UP-TO-DATE，没有重复测试。随后以-SkipBuild完成签名、旧版升级能力、资产/私密文件排除及ELF/ZIP对齐核验。Lint仍0错误、1项既有CaptchaImage KTX建议。
- schema 5、依赖和权限不变；新增NOTIFIED复用字符串状态列。4个校方JS资产未修改，打包哈希一致。真实WebView、验证码、教务数据范围、Android 16锁屏静默与声音未代测，不等同于上述电脑测试。
- 优先资料与外部模型协作实际结果见[参考记录](REMINDER-REFERENCES.md)：首段DeepSeek答复被截断，一次限定字数的收尾复核完整返回，未调用Gemini或发送敏感资料。
- 最终交付`dist/Qingke-1.2.0.apk`，8296440字节，SHA-256 `c30164066f2f5fb8479dd5a3768543b3a11cefd03577450afc47835443ccc760`；交付副本与相邻校验文件一致。


## 1.2.1同步完成提示（2026-11-02）

- 使用本次已记录的同步结果，在界面可见时弹出“同步成功，课表已更新”或“同步成功，课表已是最新”。未执行、失败、旧状态不误报；后台不弹提示。
- 执行现有发布脚本，Gradle阶段1分21秒，244项测试通过、0失败/错误/跳过，Lint 0错误/1项既有KTX提示；未为这项简单提示新增测试。原签名、升级链、资源、私密文件排除和对齐核验通过。
- 优先核对当前best-of-BITs索引（HTTP 200），本次复用项目已有同步结果和Toast，不引入外部实现、依赖或权限。
- 交付`dist/Qingke-1.2.1.apk`，8296440字节，SHA-256 `e99877ac305f406c1f585fa75e9f179bf9de5fd347d69b4d904c75d39271d24d`。尚未在手机代测提示显示。

