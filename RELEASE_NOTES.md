## DSH 移动端 v1.0.2（versionCode: 7）

**修复（真机反馈）**
- 宿主设置 / 渠道 / 默认模型报 `settings service is absent`：改为中文说明 + 电脑端修复步骤（可一键复制命令）；渠道页回落为只读的提供方与模型清单。
- DeepSeek 账号页 400：按契约带上 version / locale / timezoneOffsetSeconds，改为资料 + 余额卡片。
- 新建自建渠道：新增 API Key 输入框（可显示 / 隐藏）；宿主没有 Key 时由手机直接获取模型清单；保存后提示把 `OFM_<ID>_KEY` 配到电脑的 `~/.dsh/.env`。
- 插件管理：插件管理器不可用时管理按钮停用并说明原因；关键模块被停用时醒目提示。
- 移动端插件页：版本徽章、自更新状态（人话）、上次更新结果、待确认更新、操作按钮。
- 所有页面去掉原始 JSON 堆砌，改为带中文标签的字段卡片（保留「原始数据」开关）。

**新功能**
- 概览首页、全新配色与排版、骨架屏加载、可滚动不换行的标签栏、统一的错误卡片。
- App 内检查更新（GitHub Releases，国内镜像回退，SHA-256 校验，系统安装器）。
- 内置浏览器：经加密通道打开电脑上的本地端口与 DSH 网页版。
- MCP 服务器管理（增删改、启停），技能安装（网址 / zip / 粘贴）与启停。
- 聊天：后台任务条（可取消）、过程时间线、语音输入。
- 分享到 App：发到新对话或上传到工作区；多宿主快速切换；平板 / 横屏双栏与侧栏导航；屏幕方向与布局设置。
- 通知分类开关（审批 / 完成 / 子代理）；语言切换（简体中文 / English：主要页面标题、导航与常用按钮；详细文案仍以中文为主）。

AI 生成的内容均带「AI 生成」标识。用同一签名证书，可直接覆盖安装 1.0.x。

---

## DSH Mobile v1.0.2 (versionCode: 7)

**Fixes (from real-device feedback)**
- Host settings / channels / default model showing `settings service is absent`: now a plain explanation plus step-by-step host-side fixes (copyable commands); the channels page falls back to a read-only list of providers and models.
- DeepSeek account page HTTP 400: requests now carry version / locale / timezoneOffsetSeconds per the contract; shown as profile + balance cards.
- Custom channels: new API Key field (show/hide); if the host has no key, the phone fetches the model list directly; after saving, the app explains how to put `OFM_<ID>_KEY` into `~/.dsh/.env` on the computer.
- Plugin manager: management buttons are disabled with a reason when the host's plugin manager is unavailable; a prominent warning when key modules are disabled.
- Mobile plugin page: version badge, human-readable self-update status, last update result, pending updates, action buttons.
- Raw JSON dumps replaced by labelled field cards everywhere (a "raw data" toggle remains).

**New**
- Overview home, new colour scheme and typography, skeleton loading, scrollable tab bars, unified error cards.
- In-app update check (GitHub Releases with China mirror fallback, SHA-256 verification, system installer).
- Built-in browser: open local ports on the computer and the DSH web UI through the encrypted channel.
- MCP server management (add/edit/delete, enable/disable); skill install (URL / zip / paste) and enable/disable.
- Chat: background-task bar (cancellable), process timeline, voice input.
- Share to the app (new chat or upload to a workspace); quick host switching; two-pane layout and navigation rail on tablets/landscape; orientation and layout settings.
- Per-category notification switches (approvals / completions / subagents); language switch (简体中文 / English — main screen titles, navigation and common buttons; detailed texts are still mostly Chinese).

AI-generated content is labelled "AI-generated". Signed with the same certificate as 1.0.x, so it installs over 1.0.0/1.0.1 directly.
