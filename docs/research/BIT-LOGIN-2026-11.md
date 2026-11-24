# 北理工登录方案核实与实践

查阅日期：2026-11-09。先查用户指定的 [best-of-BITs](https://ydx-2147483647.github.io/best-of-bits/)，再读取候选仓库当前 README、源码、测试和许可证。GitHub REST 查询受到公共 IP 限流，使用公开仓库 ZIP 和 git ls-remote 核实；没有调用第三方代登录服务器。

## 方案比较

| 方案 | 当前源码情况与平台 | 本项目决定 |
| --- | --- | --- |
| [BIT101-Android](https://github.com/BIT101-dev/BIT101-Android) | 原生 Android/Compose，使用 BIT-Login SDK，并处理教学中心会话初始化、Cookie、课表服务跳转；AGPL-3.0 | 参考认证成功与教务会话成功需分别验证的设计。未复制其代码或引入整套客户端 |
| [BIT-Login](https://github.com/BIT101-dev/BIT-Login) | Kotlin 多平台 Android/JVM SDK + Ktor 服务，包含新版 SourceID、风险令牌、图形/短信验证码与教务接口；当前快照根目录未见 LICENSE，不能据公开可读推断可自由复制。main=`f999a47f4f99a68d2d087a3127feffdb9703caa1` | 能力较全面，但依赖和接入范围较大；此次不将整套 SDK 捆入轻课。接口行为需与校方页面互证 |
| [bit-admin/bit-sso](https://github.com/bit-admin/bit-sso) | Node.js/Electron/Worker，MIT；源码包含 AES 和传统表单请求，登录请求没有当前风险令牌处理，验证码字段固定空 | 不采用，不能仅凭 README 的“完整登录”认定适配当前学校系统 |
| [windlandneko/bit-autologin](https://github.com/windlandneko/bit-autologin) | 浏览器用户脚本，MIT；CHANGELOG 2.0.0 明确适配 SourceID 风险令牌；6 次提交，成熟度证据有限，不能宣称最成熟。main=`ad568bb03353fdbd0fec7821494fa693e632295c` | 采用其协议文件中适合本地 WebView 的状态读取、Web Crypto 加密和风险认证流程，保留许可证；按安卓生命周期与验证码流程做适配 |

## 校方当前结构

匿名 GET `https://sso.bit.edu.cn/cas/login` 返回 200；实际 HTML 中 `current-login-type=UsernamePassword`、`login-rule-type=normal`、`riskSystemSwitch=USTC`，包含 `login-croypto`、`login-page-flowkey`、验证码状态和 siteId/targetSystem 等字段。动态加密密钥、execution 和会话 Cookie 不写入本文或外部模型提示。

继续核实校方公开的 `/gate/public/utils/loginNew.js` 和 `/gate/public/deploy/deploy.js`；后者公开提供 `getCsrfKeyValue`，受保护请求使用 `Csrf-Key` 和 MD5 后的 `Csrf-Value`。适配器复用网页已有函数，未自行复制无许可证 SDK 的实现。

## 实际接入

- `assets/bit-sso-protocol.js`：已知普通密码认证时，在学校原有 WebView/Cookie 会话中检查账号是否需验证码，取得网页指纹和风险令牌，用页面当次密钥加密密码、captcha_payload、risk_payload，并提交当前 CAS 地址，保留 service 参数。
- `bit-login-helper.js`：保持原表单输入与验证码处理；已有验证码、其他认证方式或协议能力不匹配时使用原路径。账户预检要求验证码时不直接提交密码，交由原站表单触发验证码和原生弹窗。
- `BitLoginController`：轮询异步结果；取消、暂停或销毁会话会停止尚未提交的请求；同一操作不会重复提交。不输出请求体、密码、Cookie 或含会话的 URL。
- 成功标准仍是进入课表页、读到有效课程并通过原有导入规则，不能把请求已提交或获得某个 Cookie 显示为同步成功。
- MIT 许可随 APK 放入 `assets/third-party/bit-autologin-LICENSE.txt`；发布脚本核对新脚本及许可证与测试源码一致。

## 验证与边界

网页侧 33 项检查通过，含新协议真实适配代码的 AES 独立向量、当前 flow/service、风险字段、受保护请求头、避免重复提交、验证码回退、取消、页面改变和错误响应。网络响应使用固定虚构数据，不是对学校真实账号的登录测试。

本机实际读取了匿名校方页面、公开脚本及浏览器中动态渲染后的登录表单。没有已连接、可操作的手机学校会话；真实账号认证、学校临时风控与验证码需安装后验证，尚不能宣称端到端通过。其他验证结果见版本发布记录。

### 动态页面兼容性补验

2026-11-09在内置浏览器只读核实了实际渲染结果：普通密码表单为`normalLoginForm`，相对提交地址为`login`、方法为POST；账号控件为`#nameInput`，密码控件没有name/id、但type=password；验证码使用可见`name=captcha_code`输入和`.code-img`的80×28 blob图片，同时存在同名隐藏输入和独立的autoLoginForm。提交按钮显示“立即登录”、type=submit。

基于这一结构补充1项不含真实数据的兼容性检查，验证既有脚本能识别无name的密码输入、正确定位验证码图像、不填写隐藏同名控件，且输入验证码前不点击提交。协议适配文件现有7项检查全部通过，其余既有27项网页检查的代码及生产脚本没有变化。此补验没有更改APK，1.3.0安装包及SHA-256仍有效。

浏览器初次自动读取超时，按已连接浏览器的文档改用DOM快照及只读表单检查后成功。没有在真实学校页面填写或提交账号、密码、验证码；没有识别或解答图片内容。再次检查ADB仍无设备，手机真实登录与同步结果尚待用户反馈。

DeepSeek Flash 做了一次有边界的独立代码审查，返回因输出上限截断；其建议涉及未知 fallback 返回值、假设页面元素类型和同步代码竞态，回查源码、测试和校方 HTML 后不构成已证实缺陷，未机械采纳，也不将该审查视为验收通过证据。

## 1.3.1 真机失败后的修复

用户反馈1.3.0点击同步后“一直等待，没有结果”，真实认证验收未通过。代码复核确认：SourceID操作达到submitted后仍统一返回pending，因此校方同页出现验证码或需要重试时，challenge/code/inspect会被拦截。已将pending限制为实际进行中的请求，提交后的页面交回既有表单检查；新增同页验证码回归能覆盖这一缺陷。

预检/风险API异常时，若尚未POST、未取消且flow未更换，回退校方原有登录处理一次；POST已开始后不自动重试。首页增加阶段、取消、失败位置与校方页面入口；人工等待原先移除全部期限，现设置5分钟期限。新增实际SchoolSnapshotFetcher的60秒网络无响应、5分钟账号等待及用户取消检查，使用真实WebView生命周期与替代JS回调，不连接学校或输入真实凭据。

本次再次使用DeepSeek Flash对同步协程和清理流程做有边界的独立复核，返回完整。其关于初始化阶段取消与清理异常的建议经回查代码未被确认为本次手机故障根因；当前取消只在独立Job建立后对用户开放，取消释放和重试由回归验证。不因模型意见额外扩展为大规模重构。根因判定仍限于已复现代码缺陷，1.3.1实际账号同步需手机复测。
