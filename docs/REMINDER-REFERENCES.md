# 本次参考资料（2026-10-31）

按用户AGENTS要求，开始提醒修复前先读取本地资料库入口和北理工资源条目，并访问当前的[best-of-BITs](https://ydx-2147483647.github.io/best-of-bits/)。索引列出BIT101-dev/BIT101-Android，进入对应项目核实。

- [BIT101 Android README](https://github.com/BIT101-dev/BIT101-Android)：通过main分支raw README成功读取；文档说明Android 8+、Compose/Room、课表及乐学日历能力，适用系统与本项目有重叠。
- [提交动态](https://github.com/BIT101-dev/BIT101-Android/commits/main.atom)：成功获取，最新更新2026-10-26T17:45:45Z，维护状态有近期活动。
- GitHub API限流，一次HTML访问失败；改用raw README与Atom核实，没有把失败响应当作项目内容。
- README未发现可直接采用的持续响铃实现。本次使用现有Android平台能力，不复制第三方源码或增加库。索引/README快照在忽略的app/build/reference-research目录，仅作本地调查记录。

## 2026-11-02补充核实与协作

再次先读本地资料库并获取当前best-of-BITs；受限网络首次失败，经正常权限流程成功。进入BIT101 Android当前README及提交Atom，核实Android 8+、SDK36、BIT-Login与教学中心适配信息，提交动态最近更新仍为2026-10-26T17:45:45Z。GitHub树API限流，源码压缩包EOF、浅克隆连接重置；未把失败结果当作源码证据，未复制第三方实现或添加库。

登录已由用户澄清恢复，故复用本项目已验证的WebView、原生登录及加密存储；结构化教务接口另需协议及真机核实，本次不采用。DeepSeek以现有配置的deepseek-flash对通用设计独立复核：一次答复末尾截断，随后一次限定350字收尾得到finish_reason=stop。实际参考并核查登录互斥/取消、学期与修订号、NOTIFIED去重及占用边界，业务代码由本机检查负责。两次共2579 tokens；未发送任何真实账号、密码、课表、Cookie或密钥，未调用Gemini。
