## DSH 移动端 v1.0.3（versionCode: 8）

对齐鸿蒙客户端与移动端契约的几项差距：

**新功能**
- **离线缓存**：会话列表和每个会话最近 200 条消息按电脑分开存在手机上；断网或中转断开时显示缓存（标明时间），联网后自动刷新；记住每个会话的阅读位置。「App 设置 → 离线缓存」可查看占用和清空。
- **排队消息可反悔**：运行中排队的消息在 AI 处理前可以编辑、撤回，或一键改为立即插话；发出的消息行会标「已插话注入当前步」或「已排队」，发送后开关自动复位为排队。
- **本轮结束摘要卡**：一轮跑完（或停止）后，在对话末尾显示改了哪些文件（行数，点开看 diff）、产出文件现在还在不在、做了什么 / 看到了什么 / 没做完的 / 对外发出几次。
- **全局默认模型选择器**：在「模型与渠道 → 默认模型与提供方」里直接选。App 会先在宿主设置里确认默认模型的唯一存放位置，写入后读回校验，对不上就尝试恢复原值；确认不了就只读并说明原因，不会乱写配置。
- **宿主语音识别**：电脑上的 DSH 开了语音识别时，手机录音交给电脑识别（解决国产 ROM 没有系统识别服务的问题）；不可用时自动用手机识别。可在「App 设置 → 语音识别」切换。
- **桌面小组件**：显示当前电脑连接状态、运行中 / 待处理数量和最近 4 个会话，点会话直接进入。
- 旁问（插件暂不支持时会如实说明）、团队模式开关、定时任务详情、Git 仓库概览、把会话移动到其它工作区。
- 接口控制台：POST 写操作发送前二次确认，请求体 JSON 实时校验与一键格式化，可直接粘贴完整路径并自动拆出查询参数。
- 聊天、会话列表、App 设置页的文案补齐英文。

**说明**
- 审批「总是允许」规则暂未提供：宿主插件（0.5.144 / 0.5.188）还没有实现 `approval/rules` 接口。
- 宿主语音识别需要在电脑上的 DSH 插件面板「语音」页配好识别服务。

AI 生成的内容均带「AI 生成」标识。用同一签名证书，可直接覆盖安装 1.0.x。

---

## DSH Mobile v1.0.3 (versionCode: 8)

Closes the remaining gaps against the HarmonyOS client and the mobile contract:

**New**
- **Offline cache**: the session list and the latest 200 messages per session are stored on the phone per host; shown (with a timestamp) when offline or the relay drops, refreshed automatically when back online; reading position remembered. See *App settings → Offline cache*.
- **Queued messages**: edit, withdraw, or turn a queued message into an immediate steer before the AI picks it up; sent rows are marked "steered into current step" or "queued", and the toggle resets to queue after sending.
- **End-of-run summary card**: after a turn finishes or is stopped — changed files (line counts, tap for diff), whether artifacts still exist, what was done / seen / left unfinished, outbound action count.
- **Global default-model picker** under *Models & channels → Default model & providers*: locates the single confirmed storage spot in host settings, writes, reads back to verify and restores on mismatch; read-only with an explanation when the location can't be confirmed.
- **Host speech recognition**: when DSH on the computer has a voice provider, the phone records and the computer transcribes (works on ROMs without a system recognizer); falls back to the phone recognizer. Switch under *App settings → Speech recognition*.
- **Home-screen widget**: host status, running / waiting counts and the 4 most recent sessions; tap a session to open it.
- Side question (explains honestly when the plugin doesn't support it), team mode toggle, schedule details, Git repository overview, move a session to another workspace.
- API console: confirmation before POST writes, live JSON validation and formatting, paste full paths with automatic query splitting.
- English strings for chat, session list and app settings.

**Notes**
- "Always allow" approval rules are not available yet: the host plugin (0.5.144 / 0.5.188) has not implemented `approval/rules`.
- Host speech recognition requires a voice provider configured in the plugin panel's Voice page on the computer.

AI-generated content is labelled. Signed with the same certificate as 1.0.x, so it installs over earlier versions directly.
