# 轻课 · 北理工网页版（移动端 PWA）

专为**北京理工大学**学生打造的移动端网页版课表，完整延续安卓版「轻课 1.8.1」的北理工规则与功能，不涉及其他高校。

## 主要功能

1. **一屏 17 行紧凑周课表**：
   - 北理工本科作息：早间 `07:00—08:00`（2 行）+ 第 1—13 节 `08:00—20:55` + 晚间 `21:15—23:00`（2 行），按北京时间（`Asia/Shanghai`）计算。
   - 自动省略地点开头的「良乡校区」（详情页保留完整地点），并列排布重叠卡片。
   - 今日表头/整列底色、当前时段边框高亮、课间边界标记，支持手机左右滑动切换教学周。
2. **个人日程、重复日程与截止待办**：
   - 点击课表空白格快速带入日期、起点和默认时长；支持修改开始日期与时刻、常用标题预设。
   - 支持单次或重复日程（每天、每个工作日、每周、每月，最多 365 次），保存前检查课程与日程真实时间冲突。
   - 独立「日程」与「截止待办」页面，自动计算逾期状态。
3. **北理工统一身份认证直连同步与离线导入**：
   - 配套零依赖 Node.js 服务同源转发，复刻北理工 `sso.bit.edu.cn` / `webvpn.bit.edu.cn` 与教学中心 `wdkbby` 接口，支持自动/校园网/校外 WebVPN 线路、图形验证码、短信二次验证、设备信任以及自动调用 `cxzkbrq.do` 校准第 1 周周一。
   - 密码与校方会话仅存服务端内存，不落盘保存；并保留「离线文本 / JSON 导入」入口，支持粘贴 `cxxszhxqkb.do` 响应或课表文本预览核对后导入。
4. **AI 消息转日程（DeepSeek）**：
   - 支持粘贴通知文本并设定消息日期，调用用户自己的 DeepSeek API 密钥（仅保存在本机浏览器）提取日程/待办草稿，核对原文依据后加入课表或待办。
5. **网页提醒、`.ics` 日历导出与数据备份**：
   - 页面打开时支持浏览器通知与原版 `reminder_chime.wav` 响铃提醒（含试响与停止）。
   - 支持一键导出标准 `.ics` 日历（含课程/日程提前提醒），方便导入 iPhone / 安卓系统日历获得离线闹钟级提醒；支持完整 JSON 备份导入导出。

## 启动与手机访问

需要 Node.js 20+，无需安装任何第三方依赖：

```powershell
cd C:\Users\lzx21\Documents\schedule\web
node server.mjs
```

- 电脑本机打开：`http://127.0.0.1:8787`
- 手机访问（同一局域网 Wi-Fi）：将 `127.0.0.1` 替换为电脑局域网 IP，例如 `http://192.168.x.x:8787`。
- 若部署到公网 HTTPS 域名，支持在手机 Safari / Chrome 中通过「添加到主屏幕」作为 PWA 离线使用；若仅把 `web/public/` 部署为纯静态页面，仍可离线使用周课表、日程待办、AI 识别、文本/JSON 导入和 `.ics` 导出，并在「设置」填写自建同步服务地址以启用统一认证直连。

## 运行测试

```powershell
cd C:\Users\lzx21\Documents\schedule\web
node --test test/*.test.mjs
```

## 部署到 Cloudflare Pages

已配置 Cloudflare Pages 与 Pages Functions：

- 线上地址：`https://qingke-bit.pages.dev`
- 配置文件：`wrangler.json`（`pages_build_output_dir = "public"`，`compatibility_flags = ["nodejs_compat"]`）
- 云函数入口：`functions/api/[[path]].js` 与共享路由 `lib/apiHandler.js`，支持跨无状态 Worker 实例使用 `AES-256-GCM` 密封多步验证码/短信挑战令牌，需在 Pages 环境配置运行期密钥 `BIT_SESSION_SECRET`。
- 静态响应头：`public/_headers`
