# DSH 移动端（Android）

[DeepSeek Harness（DSH）](https://github.com/WNLUO/dsh-mobile-plugin) 的 Android 原生客户端：Kotlin + Jetpack Compose + Material 3。
在手机上与电脑上的 DSH 加密配对，聊天、审批、管理插件 / 模型渠道 / 宿主设置 / 定时任务 / 工作区与 Git，全部在 App 里完成。

> 功能蓝本与协议实现移植自本作者的鸿蒙客户端 [qdmz/dsh-harmony-app](https://github.com/qdmz/dsh-harmony-app)（E2EE 与配对已在真宿主上验证），
> 后端契约来自 [WNLUO/dsh-mobile-plugin](https://github.com/WNLUO/dsh-mobile-plugin)（MIT）的 `docs/mobile-api-contract.md` 与 `lib/mobile/*`。

## 下载

- 最新版 APK：<https://github.com/qdmz/dsh-android-app/releases/latest>
- 每次提交的构建产物：仓库 **Actions** 页面 → 对应运行 → Artifacts

要求 Android 8.0（API 26）及以上。安装时需允许「安装未知来源应用」。

## 与电脑配对

1. 电脑上运行 DSH 并启用 **dsh-mobile-plugin**（移动端插件），在插件面板里打开「远程控制」，配好**中转地址**或打开**局域网直连**。
2. 面板上会显示配对二维码（无图形界面的服务器可在终端运行 `dsh-mobile-plugin-pair` 打印二维码与邀请文本）。
3. 手机打开「DSH 移动端」：
   - 点 **扫码配对** 扫二维码；或
   - 复制 `dshpair://v1?data=…` 邀请文本，粘贴到输入框点「用邀请文本配对」（也可直接点开 `dshpair://` 链接，或从其它 App 分享这段文字给本 App）。
4. 配对成功后自动进入会话列表。一张二维码只能用一次，配好后电脑会自动换票据。

连接方式：二维码里的局域网 / 直连地址优先（同一 Wi-Fi 时最快），服务商 http 线路其次，中转兜底；之后可在「设备与连接」里从宿主刷新线路、手动添加 / 切换 / 探活。

## 安全

- 协议 v2：配对用票据派生的 `pairKey` 加密（HKDF-SHA256 + AES-256-GCM），回包必须解密，**绝不回退明文**；
  之后每条请求都用设备主密钥派生的 up/down/sig 三把密钥加密信封 + HMAC 签名（签的是线上密文），私密参数（路径、搜索词）放进加密头 `X-Dsh-Params`，流式 SSE 与文件分块逐帧加密。
- 中转只做转发，看不到内容。
- 设备主密钥与 T1 凭据保存在 **EncryptedSharedPreferences**（Android Keystore 主密钥），不参与云备份。
- 「App 设置 → 加密协议自检」在手机上用宿主测试向量逐字节自检；同一组向量也是 CI 单元测试。
- AI 输出（回复、计划、AI 提交信息、提问）都带 **「AI 生成」** 标识。

## 功能

| 模块 | 功能 |
| --- | --- |
| 会话 | 列表（置顶、运行中 / 待审批 / 出错 / 完成标记、事件流即时刷新）、标题 / 目录搜索 + 宿主正文检索、新建（选工作区 / Agent 预设）、重命名、置顶、归档 / 恢复（运行中确认后停止并归档）、清空已归档、分叉 |
| 聊天 | SSE 流式输出、过程步骤（实时 live-steps，点开看参数 / 输出 / 文件 diff / 思考）、Markdown（代码高亮、表格、任务列表）、图片消息、交付文件预览、审批卡（允许一次 / 拒绝附理由）、提问卡与计划评审、运行中**排队 / 插话（steer）**、停止、失败重发（clientMessageId 去重）、断线轮询 + 指数退避重连、加载更早消息 |
| 模型 | 会话内切换模型与推理强度（select-model，失败则随下一条消息带上） |
| 附件 | 图片（大图自动压缩，超限走分片上传换 uploadId）、**任意文件**分片上传到电脑收件箱后以 `@路径` 提及；上传优先 **v3 二进制分片**，老宿主回落 v2 base64 分片 |
| 子代理 | 列表（模式 / 活动 / 在线）、查看消息、续话（文本 + 图片，按宿主能力）、打断 |
| 会话工具 | 会话统计、可用命令与技能、会话目标、导出会话日志（ZIP 保存到 下载/DSH） |
| 工作区与文件 | 工作区增删改、目录选择器（磁盘根 / 主目录 / 新建文件夹）、文件浏览、文件预览（代码高亮、Markdown、图片）、保存到手机、上传到当前目录、新建 / 重命名 / 删除文件、暂停插件写入项目、收件箱 |
| Git | 状态（暂存 / 未暂存 / 未跟踪 / 冲突）、单文件 diff、暂存 / 取消暂存、提交、**AI 写提交信息**（可选模型）、推送、历史与提交详情、分支切换 / 新建、多仓库切换、**GitHub PR**：列表、检查、评论、标为可评审、合并（squash / merge） |
| 插件管理 | 已安装插件（启用 / 停用、说明文档、版本列表与安全更新、卸载、npm 源选择）、运行中模块、**插件市场**搜索与安装（先 inspect 再装，进度轮询、可取消）、按包名 / git 地址安装、移动端插件自身（版本、检查 / 立即更新、自动更新开关、推迟） |
| 模型与渠道 | 渠道列表（自建 / 外部）、**新建 / 编辑 / 删除自建渠道**（协议、Base URL、宿主代问模型清单、勾选模型）、官方内置渠道一键导入、**模型能力配置**（上下文 / 最大输出 / 读图 / 推理档位，可从公开参数库搜索填充）、默认模型等模型相关设置、提供方清单、DeepSeek 账号（只读） |
| 宿主设置 | 全部设置命名空间（含插件设置），按字段元数据画开关 / 点选 / 数字 / 文本，其余字段 JSON 编辑，按路径 set / unset，revision 乐观并发，密钥槽状态 |
| 定时任务 | 列表、暂停 / 恢复、立即运行、删除、运行历史、新建 / 编辑（间隔、每天、每周、Cron、指定时刻、延时、RRULE；投递到指定会话 / 新会话），会话内快速创建 |
| Agent 预设与技能 | 预设查看、复制、删除、设为默认；技能列表、查看 / 编辑（revision CAS）、新建、删除、回收站恢复 |
| 设备与连接 | 当前电脑信息、连接线路管理、宿主状态、多台电脑切换、配对另一台、解除配对（吊销凭据）、已配对设备吊销、**中转与局域网配置**（开关、地址、端口、策略、重连、诊断、探测、检查端口、重启边车）、收件箱清理与自动清理、过程播报开关 |
| 其它 | 用量统计、**接口控制台**（对任意契约端点发加密请求，排障 / 覆盖未做专门界面的端点）、浅色 / 深色 / 动态取色主题、本地通知（审批 / 提问 / 完成 / 出错）、后台保持连接（前台服务） |

## 契约不支持 / 未实现的部分

**契约本身不支持（App 无法做到）**

- **远程推送**：宿主推送只走 APNs（`push-notify.js`），没有 FCM / 其它 Android 推送通道的 token 上报端点。App 只能在进程存活时（前台，或开启「后台保持连接」前台服务）由事件流驱动本地通知；进程被系统杀掉后收不到提醒。
- **在手机上填写渠道 API Key**：`channels/*` 明确「鉴权 Key 不经过这里」，自建渠道的 Key 由电脑端凭据（引用名 `OFM_<渠道ID>_KEY`）提供；宿主设置接口对密钥只回「是否已设置」。App 在宿主设置里保留了「写入密钥槽」入口（走 settings.mutate），宿主不接受时会如实报错。
- **DeepSeek 账号登录 / 充值**：`deepseek-account` 只读投影。
- **v1 六位手输配对码**：契约明确新客户端不应实现，App 只支持扫码 / 粘贴 v2 邀请。
- **压缩响应（`X-Dsh-Accept-Enc: g` / `z` 字段）**：契约标注「待补」，App 不协商压缩。
- 宿主侧只读或刻意不开放的能力：插件 / 宿主内置渠道不可编辑；仅官方内置渠道可导入；PR 合并只支持 squash / merge（不支持 rebase）；推送永不强制、不收分支名。

**契约有、但本版没做专门界面（可在「接口控制台」直接调用）**

- 扩展卡片与扩展市场（`/extension/*`）、宠物包（`/pet/*`）、语音（`/voice/*`，含 WebSocket 流）、手机控制（`/phone/*`）、内置浏览器预览（`/preview`，WebSocket 升级）
- Forge 评审与官方工作树（`/git/forge/*`、`/git/worktree/*`）、`/git/overview`
- 后台任务（`/jobs/*`）、总管账本（`/supervisor/*`）、换机同步券（`/sync/*`）、历史密钥离线快照（`historyKey` 只落盘不用）
- 会话的 side-question、team-mode、model-option、queue/update、run-timeline、stop-summary、changes、artifacts 等细分端点
- `/tunnel`、`/p2p/rendezvous` 点对点隧道（App 只走 HTTP 直连 / 中转两条路）、远程电脑（`/remote-computers/*`）

## 构建

```bash
# 协议核心（纯 JVM，可在任何平台跑）：E2EE 向量、配对与信封的 MockWebServer 端到端测试
./gradlew :core:test

# 真宿主联调（可选）：用一张新二维码的邀请文本
DSH_PAIR_TEXT='dshpair://v1?data=...' ./gradlew :core:test --tests '*LiveHostTest*'

# Android APK（需要 Android SDK）
./gradlew :app:assembleRelease
```

CI（`.github/workflows/android.yml`）：每次推送跑单元测试并构建 release APK（上传为 Artifact）。
签名密钥取自仓库 Secrets `DSH_KEYSTORE_BASE64`（keystore 的 base64）/ `DSH_KEYSTORE_PASSWORD` / `DSH_KEY_ALIAS` / `DSH_KEY_PASSWORD`；
配置了这 4 个 Secrets 后，推送 `v*` 标签会自动用发布密钥签名并创建 GitHub Release。未配置时 CI 用临时 debug 密钥签名，只产出 Artifact。

正式发布的 APK 签名证书（SHA-256）：`DF:C4:62:C0:0F:3A:1C:0A:98:DD:C3:29:D9:81:2A:41:BF:F3:4E:16:38:59:CC:8E:CE:BB:6D:7A:BD:73:A0:13`
（CN=DSH Mobile, O=qdmz, C=CN）。Release 页的 APK 用它签名；Actions Artifact 在未配置 Secrets 时是 debug 签名，两者不能互相覆盖安装。

项目结构：

```
core/   协议核心（Kotlin/JVM）：Bytes、E2ee、Pairing、ApiClient（信封/签名/SSE/分块下载/v3 上传）、Endpoints、Frames、SelfTest
app/    Android 应用：Compose 界面、EncryptedSharedPreferences 存储、事件流守望与本地通知、前台服务
```

## 许可

MIT。依赖：OkHttp、kotlinx.serialization、Coil、AndroidX、ZXing Android Embedded（Apache-2.0）。
