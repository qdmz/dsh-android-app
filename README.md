[English](README.en.md) | 简体中文

# DSH 移动端（Android）

[DeepSeek Harness（DSH）](https://github.com/WNLUO/dsh-mobile-plugin) 的 Android 原生客户端：Kotlin + Jetpack Compose + Material 3。
在手机上与电脑上的 DSH 加密配对，聊天、审批、扩展页、收藏离线库、产物文件预览、管理插件 / 模型渠道 / 消息通道 / 宿主设置 / 定时任务 / 工作区与 Git，还能**拉一个群**让 Claude Code、Codex、Gemini CLI、Qwen Code、OpenCode、Pi 和 DSH 一起做事，全部在 App 里完成。

> 功能蓝本与协议实现移植自本作者的鸿蒙客户端 [qdmz/dsh-harmony-app](https://github.com/qdmz/dsh-harmony-app)（E2EE 与配对已在真宿主上验证），
> 后端契约来自 [WNLUO/dsh-mobile-plugin](https://github.com/WNLUO/dsh-mobile-plugin)（MIT）的 `docs/mobile-api-contract.md` 与 `lib/mobile/*`。

## 本地调试

使用 JDK 17 和 Android SDK 35，运行 `./gradlew :core:test :app:testReleaseUnitTest :app:assembleDebug`（Windows 用 `gradlew.bat`）。调试包位于 `app/build/outputs/apk/debug/app-debug.apk`，显示名为 DSH Debug，包名 `com.qdmz.dsh.debug`，与正式版分开安装、独立配对。仓库内的调试密钥是公开的，仅用于测试，请勿用于生产。

## 新手入口

第一次用？看 **[新手使用指南](docs/beginner-guide.md)**：服务器部署（[Linux 一键脚本](scripts/install-linux.sh) / [Windows 一键脚本](scripts/install-windows.ps1)）→ 手机装 App → 扫码/相册导入配对 → 常见问题。想在电脑上用：见下方「[桌面版（Windows / Linux）](#桌面版windows--linux)」。

## v1.1.19 快照/拉取回落扩展 + 稳定性修复

- 快照与 Git 拉取在移动插件没有接口（404）时自动改走独立扩展 dsh-mobile-devtools，两边都没有才提示安装并给命令；服务器浏览器开发面板连不上 CDP 时说明 9222/9223 端口修法。
- devtools 未装的降级卡给安装命令；Gitee/快照/本地文件等列表防重复 key 闪退；扩展包 Companion 1.0.10；CI 加 Kotlin 未闭合注释检查。

## v1.1.18 聊天重试与离线草稿修复

- 重试沿用原消息 ID、图片、插话模式和模型选择。不同电脑和父会话的离线草稿不再混用。旧草稿若无法确认所属电脑，只能手动复制到输入框。
- 等待多附件准备完毕再发送，大图先下采样；修复 Companion 冷启动连接中断时未重试的问题。

## v1.1.17 一键克隆 + SSH 密钥 + GitHub Actions 修复

- Gitee 页仓库卡片「克隆到工作区」：克隆到宿主机 ~/code/<repo>（SSH 钥匙优先、公开仓 HTTPS、私有仓弹窗给公钥引导添加），需扩展 dsh-mobile-devtools 0.3.3。
- 抽屉新增「SSH 密钥」页：Gitee/GitHub 各一把宿主机钥匙（生成/复制公钥/指纹/测试连接/平台 SSH 设置页），页内手动克隆 GitHub 仓库。
- GitHub Actions 改走 Companion 本机 MCP（令牌在加密保险库），修真机报未连接。

## v1.1.16 真机反馈修复

- 连接器：宿主 Companion 过旧不含 Gitee 时补占位卡提示更新，不再整行消失（真能连 Gitee 需更新宿主 Companion）。
- 构建：进页不再报「需要 jobId」，构建类型与扩展白名单 kind 对齐。
- 项目记忆：修同名技能点「技能」闪退。
- 快照：单独 401 时提示宿主快照补丁/权限被升级覆盖，不再误报设备凭据失效。

## v1.1.15 功能补齐一至三期 + Gitee 连接器

- **一期第二版**：抽屉新增「数据库」（SQLite/MySQL/PostgreSQL 只读查询、表结构、CSV 导出，密码走凭据库）、「代码搜索」（宿主 ripgrep 全文搜索点击定位行）；服务器浏览器新增控制台/网络/Cookie 面板与 JS 执行；Git 面板补全 status/diff/add/commit/log 与 GitHub Actions（宿主独立扩展 dsh-mobile-devtools 0.3.0）。
- **二期**：抽屉新增「项目信息」（类型识别、包名/版本/应用名可改、改前自动快照、编辑器主题 4 套）、「依赖」、「项目记忆」（含技能可视化）、「子代理任务」、「远端构建」（日志轮询、产物结构检查与下载）。
- **三期**：抽屉新增「本地文件」（沙盒+系统选择器授权目录、编辑、与宿主互传）、「本地代码」（本地搜索/预览/编辑回传）；离线草稿：断网发送失败自动排队、恢复后自动发送。
- **Gitee 连接器**：连接器页新增 Gitee（私人令牌存服务器凭据库），抽屉「Gitee」看仓库/PR/Issues；流水线 Gitee Go 无公开 OpenAPI，只给跳转。
- 宿主未装 devtools 0.3.0 时相关页明确降级提示，不崩溃。

## v1.1.14 首启语言选择 + 中英双语

- **首次启动先选语言**：未配对且从未选过语言时，在新手引导之前先出语言选择页（页面本身双语呈现，简体中文 / English 两个大按钮，默认高亮跟随系统语言的选项，也可点「跟随系统」）。选定后持久化，新手引导、配对页与全部界面随即按所选语言显示；老用户（已存语言偏好）不弹。
- **全界面中英双语**：引导 4 屏、配对、设置、抽屉、全部功能页与报错文案均有中英两套（`L.t` 就地双语 + core `Tr`），设置 → 语言可切换跟随系统 / 简体中文 / English，切换即时生效；Android 13+ 同步系统「按应用设置语言」。
- 本版只加首启选择与语言机制补齐，不改配对协议与签名。
- **Git 推送二次确认**：Git 页「变更」的「推送」先拉仓库预览再弹确认（分支 → 上游、领先提交数、落后/未提交改动提醒，中英双语），永不强推、不自动合并；非快进（宿主 `REJECTED` / 独立扩展 `NON_FAST_FORWARD`）、远端钩子/受保护分支拒绝（`PUSH_REJECTED`）、无上游、认证失败给可照做提示；推送成功提示推了几个提交，没有可推提示已是最新。
- **快照插件说明同步**：新手引导第 4 屏新增独立插件 `dsh-mobile-devtools`（快照与拉取，见下）说明与安装命令（中英双语）；一键部署脚本新增可选 `--with-devtools`（Windows `-WithDevtools`），从持久目录 `~/.dsh/packages/` 取 tgz 装进 profile 并核对 `bundles` 登记。

## v1.1.13 工作区快照与回滚 + Git 拉取

- **快照**（抽屉「工作」组新增「快照」，工作区菜单也可直达）：选工作区看快照列表（新→旧，自动/手动标记、时间、文件数），手动打快照（可加标签），点快照对比当前工作区（文件清单 A/M/D/R + 增删行数，点文件看行级 diff），一键回滚（二次确认，说明新增文件会被删、回滚前自动打点可再滚回）。自动快照开关与保留数（1–200，默认开/20）可在页内设置；手动快照永不自动删。快照存宿主影子 git 仓库，不碰工作区自己的 `.git`，非 git 工作区也能用；自动快照在从手机发送消息前打点。
- **Git 拉取**：Git 页「变更」新增「拉取」按钮，只做 fast-forward，绝不自动合并；已是最新、拉到多少个文件都有提示。脏工作区 / 无上游 / 本地与远端分叉 / 远端认证失败四类错误给中文可照做提示。
- **旧宿主降级**：电脑上的移动插件还没有快照 / Git 拉取接口时（404），提示「宿主版本过旧」并说明升级方法，不崩溃、其它功能不受影响。
- **独立插件 `dsh-mobile-devtools`（0.3.3，含 SSH 密钥和仓库克隆）**：快照/回滚 + git pull/push 已抽成与移动插件并存的独立插件，移动插件每日升级只换它自己那一份、不再覆盖快照功能；两边共用同一份影子快照库。安装：tgz 放持久目录 `~/.dsh/packages/` 后 `dsh plugin --profile web add ~/.dsh/packages/dsh-mobile-devtools-0.3.3.tgz`（或一键脚本带 `--with-devtools`），确认包名登记进 profile `package.json` 的 `dsh.profile.bundles`，重启 DSH 后 App 扩展页刷新即可安装「快照与拉取」。插件暂未上 npm/公开 Release，tgz 需自行保管。

## v1.1.12 自定义模型/自建渠道保存修复

- **根因**：宿主契约 `/channels/save` 新建渠道必须带 `apiKey`（写入宿主凭据库），但 App 此前从不发送该字段、界面还写「API Key（可选）」，新建自建渠道与「导入为自建渠道」恒被宿主以「API Key 不能为空」拒绝，表现为增加自定义模型保存不了（编辑已有渠道不受影响）。
- **修复**：保存时把填写的 Key 经端到端加密信封发给宿主写入凭据库；新建时 Key 必填（未填保存按钮禁用），编辑留空沿用原来的 Key。移除保存后「手动把 Key 配到电脑 .env」的引导弹窗（不再需要）。
- 全面复查其他写入路径（配对/设置/收藏/扩展/文件导出/同步券等）未发现同类契约字段缺失。

## v1.1.11 安全与合规修复（审查整改）

- **release 签名**：无正式密钥时 release 构建直接报错，不再回落 debug 签名（CI 正式签名路径不变）。
- **扩展页**：WebView 改经 WebViewAssetLoader 虚拟 https 源加载（每扩展一个子域名隔离），关闭 `allowFileAccess` / `allowContentAccess`，跳出本扩展源的导航拦截；bridge 的 fetch 只允许访问本扩展自己的 service（slug 或清单声明的 service），越界回绝。旧安装的扩展重新安装一次可刷新 service 白名单。
- **明文 HTTP 收紧**：去掉清单里的 `usesCleartextTraffic` 全放行；系统配置表达不了局域网地址段与动态配对主机，改由代码层校验（`CleartextPolicy`）——宿主连接只允许 https 任意主机、http 仅私网/本机/内网名或配对登记的候选地址，公网明文不发请求。局域网 IP 与 https 域名配对不受影响。
- **更新校验**：APK 的 SHA-256 固定从 api.github.com 的资产 digest 获取，不再从第三方镜像取校验文件或 latest.json 里的 sha256；取不到校验值就中止下载。镜像仍可用来下载 APK 本体。
- **隐私政策**：新增 [docs/privacy-policy.md](docs/privacy-policy.md)（中英，与鸿蒙共用同一口径），关于页加入口。
- **lint**：release lint 的 Error 级问题拦截构建，CI 新增 lintRelease 步骤。
- 暂缓：商店分渠道包、specialUse 前台服务 Play 声明、security-crypto 迁移（后续版本处理）。

## v1.1.10 DeepSeek 账号余额显示修复

- 「模型与渠道 → DeepSeek 账号」的充值/赠送余额此前把宿主返回的原始十进制字符串直接拼上 ¥ 显示，会出现 `¥0E-16`、`¥1.00000000`。现统一格式化为保留 2 位的货币金额（`¥0.00`、`¥1.00`）。

## v1.1.9 抽屉新增「关于」入口

- 左侧抽屉「其它」组在「App 设置」之后新增「关于」（与鸿蒙抽屉同位置），点开是独立关于页：版本 / 协议、新手引导重看、GitHub Star、服务器扩展包说明、渠道插件、投诉举报与 AI 内容标识说明。设置页里的「关于」组保留，两处共用同一份内容。

## v1.1.4 新用户欢迎引导 + 正式签名

> ⚠️ 本版起 APK 改为正式签名（证书 SHA-256 `DF:C4:62:C0:…:A0:13`）。从 1.1.x 升级需**卸载旧版后重装一次**，之后**重新配对**电脑；以后的版本可直接覆盖升级。

- 首次启动（还没配对、没看过）显示 4 屏「新手引导」，可跳过：DSH 是什么 → 在电脑/服务器一键安装（Linux/macOS、Windows 命令带复制按钮，jsDelivr/GitHub 备用，说明须 `dsh web` profile 方式运行）→ 打开配对二维码并扫码/相册导入（局域网与中转、常见报错）→ 可选扩展包与消息通道插件。最后一屏「开始配对」直达配对页；设置 → 关于、配对页可重看。
- 一键脚本 `install-linux.sh` 支持 macOS 与 `curl … | bash` 一行运行。

| <img src="docs/screenshots/v1.1.4/27-guide-intro-light.png" width="200" alt="引导 1"> | <img src="docs/screenshots/v1.1.4/28-guide-install-light.png" width="200" alt="引导 2 安装"> | <img src="docs/screenshots/v1.1.4/29-guide-pair-dark.png" width="200" alt="引导 3 配对（深色）"> | <img src="docs/screenshots/v1.1.4/30-guide-extras-dark.png" width="200" alt="引导 4 可选扩展（深色）"> |
|---|---|---|---|

## v1.1.3 扩展包提示分类 + 导航回概览

- 扩展包相关页面（终端 / 凭据 / 连接器 / 服务器浏览器 / Agent 管理 / 协作群）：服务器没装扩展包时显示中性说明 + 可折叠安装命令；加密预览管道（中转不放行 WebSocket 等）故障单独提示，不再与「未安装」混为一谈；空响应时用对照端口自动判断是线路截断还是扩展包卡住。
- 配对后默认进「概览」；抽屉切换顶层页只保留「概览 → 目标页」，返回回到概览。
- 会话产物页自取消息、缺参数入口兜底、深色模式热力图修复、关于页显示 versionCode。

## v1.1.2 相册导入配对码 + 新手指南

- **从相册导入配对码**：配对页新增按钮，二维码截图存相册时选图识别直接配对（大图采样解码防 OOM、正/反色各试一次）；换机同步页同样可从相册导入同步码。
- 收藏导出/导入、保存到下载目录时文件打不开改为明确报错，不再空指针。
- 新增新手使用指南（中英）与 Linux/Windows 一键部署脚本（幂等，见上「新手入口」）。

## v1.1.1 导航统一

- 左侧抽屉菜单补齐「产物文件」「划词入口」，与扩展页/收藏/换机同步统一显示；新功能页顶栏补菜单按钮。
- 首页「快捷入口」补齐扩展页、收藏、产物文件、协作群、Agent 管理、换机同步、划词入口、接口控制台、设备、Agent 预设。
- 新增「产物文件」全局页（聚合最近会话交付文件）与「划词入口」说明页。
- 固定 debug keystore 入仓，CI 无正式密钥时签名一致、可覆盖升级。

## v1.1.0 新增

- **扩展页宿主**（侧栏「扩展页」）：从宿主 `extension/catalog` 拉清单，整包 zip 下载到手机（sha256 核对）后 WebView 打开；bridge 按作者文档约定（fetch 经宿主 `extension/data` 代取、close/toast，写动作明确回绝），主题变量注入。
- **收藏离线内容库**（侧栏「收藏」）：聊天消息星标收藏、标签/备注、全文搜索（SQLite FTS4）、整库导出/导入备份，全部离线可用。
- **划词入口**：其它 App 选中文字 →「发送到 DSH」，可发新对话或存收藏。
- **换机同步**（侧栏「换机同步」）：偏好打包二维码导出/扫码导入（不含任何凭据，宿主需重新配对）；可向宿主申领一次性同步券。
- **产物文件管理**：对话里的 presentedFiles 与正文识别出的文件路径/链接变成文件卡片，点开预览——html 内嵌 WebView、mp4 内置播放器、图片大图、文本/Markdown 渲染，其它类型保存/分享/系统打开；聊天菜单「会话产物文件」汇总本会话全部产物（含宿主现状），拉取失败明确报错。

## 截图

**v1.0.13 新界面 + 多 Agent 协作群**（柔和灰蓝渐变底、白色大圆角卡、胶囊 chip；浅色 / 深色）：

| 拉一个群 | Agent 管理 | 群进度 · 审批 | 结论（深色） |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/v1.0.13/24-new-group-light.png" width="200" alt="拉一个群"> | <img src="docs/screenshots/v1.0.13/23-agents-light.png" width="200" alt="Agent 管理"> | <img src="docs/screenshots/v1.0.13/25-group-progress-light.png" width="200" alt="群进度"> | <img src="docs/screenshots/v1.0.13/26-group-done-dark.png" width="200" alt="结论（深色）"> |
| <img src="docs/screenshots/v1.0.13/24-new-group-dark.png" width="200" alt="拉一个群（深色）"> | <img src="docs/screenshots/v1.0.13/23-agents-dark.png" width="200" alt="Agent 管理（深色）"> | <img src="docs/screenshots/v1.0.13/04-sessions-light.png" width="200" alt="会话"> | <img src="docs/screenshots/v1.0.13/03-home-dark.png" width="200" alt="概览（深色）"> |

以下为早期版本截图：

> v1.0.9 新界面，浅色 / 深色各一张；v1.0.10 新增消息通道页；v1.0.11 新增 QQ 机器人配置页与「已运行但未登记」提示；v1.0.12 新增 QQ 页「需升级服务器插件」「生成二维码」「接口出错」状态。图片由仓库里的 Compose 截图测试（Robolectric + Roborazzi）用示例数据渲染生成，不连真实宿主；早期真机截图见 [docs/screenshots/device-v1.0.1](docs/screenshots/device-v1.0.1)。

| 概览 | 会话 | 对话 | 侧边导航 |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/v1.0.9/03-home-light.png" width="200" alt="概览"> | <img src="docs/screenshots/v1.0.9/04-sessions-light.png" width="200" alt="会话"> | <img src="docs/screenshots/v1.0.9/05-chat-light.png" width="200" alt="对话"> | <img src="docs/screenshots/v1.0.9/02-drawer-light.png" width="200" alt="侧边导航"> |
| <img src="docs/screenshots/v1.0.9/03-home-dark.png" width="200" alt="概览（深色）"> | <img src="docs/screenshots/v1.0.9/04-sessions-dark.png" width="200" alt="会话（深色）"> | <img src="docs/screenshots/v1.0.9/05-chat-dark.png" width="200" alt="对话（深色）"> | <img src="docs/screenshots/v1.0.9/02-drawer-dark.png" width="200" alt="侧边导航（深色）"> |
| **App 设置（外观 / 关于）** | **凭据** | **扩展包安装引导** | **配对** |
| <img src="docs/screenshots/v1.0.9/06-settings-light.png" width="200" alt="设置"> | <img src="docs/screenshots/v1.0.9/08-credentials-light.png" width="200" alt="凭据"> | <img src="docs/screenshots/v1.0.9/07-credentials-install-dark.png" width="200" alt="扩展包安装引导"> | <img src="docs/screenshots/v1.0.9/01-pair-dark.png" width="200" alt="配对"> |

消息通道（v1.0.10）：

| 通道列表 | 待审批 | 微信扫码绑定 + PIN | 未安装插件时 |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/v1.0.10/13-msgchannels-light.png" width="200" alt="消息通道"> | <img src="docs/screenshots/v1.0.10/14-msgchannels-approvals-light.png" width="200" alt="待审批"> | <img src="docs/screenshots/v1.0.10/15-msgchannel-wechat-light.png" width="200" alt="微信扫码绑定"> | <img src="docs/screenshots/v1.0.11/12-msgchannels-install-light.png" width="200" alt="安装引导"> |
| <img src="docs/screenshots/v1.0.10/13-msgchannels-dark.png" width="200" alt="消息通道（深色）"> | <img src="docs/screenshots/v1.0.10/14-msgchannels-approvals-dark.png" width="200" alt="待审批（深色）"> | <img src="docs/screenshots/v1.0.10/16-msgchannel-wecom-dark.png" width="200" alt="企业微信配置（深色）"> | <img src="docs/screenshots/v1.0.11/12-msgchannels-install-dark.png" width="200" alt="安装引导（深色）"> |

QQ 机器人页（v1.0.12：服务器插件需升级 / 生成二维码 / 接口出错）：

| 需升级服务器插件 | 生成二维码 | 接口出错（深色） | 扫码绑定 |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/v1.0.12/20-qqbot-upgrade-light.png" width="200" alt="需升级服务器插件"> | <img src="docs/screenshots/v1.0.12/21-qqbot-generate-light.png" width="200" alt="生成二维码"> | <img src="docs/screenshots/v1.0.12/22-qqbot-error-dark.png" width="200" alt="接口出错（深色）"> | <img src="docs/screenshots/v1.0.12/18-qqbot-bind-light.png" width="200" alt="扫码绑定"> |

QQ 机器人与探测提示（v1.0.11）：

| QQ 扫码绑定 / 手动填 | QQ 已绑定 · 设置（深色） | 已运行但没登记到手机 | 未安装插件（深色） |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/v1.0.11/18-qqbot-bind-light.png" width="200" alt="QQ 扫码绑定"> | <img src="docs/screenshots/v1.0.11/19-qqbot-bound-dark.png" width="200" alt="QQ 已绑定（深色）"> | <img src="docs/screenshots/v1.0.11/12b-msgchannels-not-registered-light.png" width="200" alt="已运行但未登记"> | <img src="docs/screenshots/v1.0.11/12b-msgchannels-not-registered-dark.png" width="200" alt="已运行但未登记（深色）"> |

平板 / 横屏双栏：

<img src="docs/screenshots/v1.0.9/11-tablet-light.png" width="720" alt="平板双栏">

## 下载

- 最新版 APK：<https://github.com/qdmz/dsh-android-app/releases/latest>
- 每次提交的构建产物：仓库 **Actions** 页面 → 对应运行 → Artifacts

要求 Android 8.0（API 26）及以上。安装时需允许「安装未知来源应用」。

**App 内更新（1.0.2 起）**：「App 设置 → 检查更新」查询 GitHub Releases，显示更新说明，下载 APK（直连慢或失败时自动换国内镜像，可在「下载线路」里指定），按大小与 `.sha256` 附件校验后交给系统安装器；也可开启「启动时自动检查（每天最多一次）」。所有 Release APK 用同一把密钥签名，可直接覆盖安装。

## 桌面版（Windows / Linux）

同一仓库的 `desktop/` 提供电脑客户端 **DSH 桌面版**（Compose Multiplatform，复用 `core/` 协议层和大部分界面），功能与安卓版对齐，单独发版（tag `desktop-vX.Y.Z`，Release 标题「DSH 桌面版」，**不是**页面上标 Latest 的那条——Latest 一直是安卓 APK）。详细说明见 [desktop/README.md](desktop/README.md)，更新记录见 [desktop/CHANGELOG.md](desktop/CHANGELOG.md)，与安卓版逐功能对照（已对齐 / 平台替代 / 缺失 / 未验证）见 [desktop/PARITY.md](desktop/PARITY.md)。

当前版本：[desktop-v0.5.1](https://github.com/qdmz/dsh-android-app/releases/tag/desktop-v0.5.1)

Linux 桌面版实际运行界面（Ubuntu / XFCE，连接宿主后）：

| 概览 | 会话 | 连接器 |
| --- | --- | --- |
| <img src="docs/screenshots/desktop-v0.2.0/dsh-desktop-linux-overview.png" width="420" alt="Linux 桌面版概览"> | <img src="docs/screenshots/desktop-v0.2.0/dsh-desktop-linux-sessions.png" width="420" alt="Linux 桌面版会话"> | <img src="docs/screenshots/desktop-v0.2.0/dsh-desktop-linux-connectors.png" width="420" alt="Linux 桌面版连接器"> |

更多截图（协作群、工作区与文件、终端、App 设置）见 [desktop/README.md](desktop/README.md#运行截图linux)。

| 系统 | 下载哪个文件 |
| --- | --- |
| Windows 10 / 11 x64 | [`DSH-Desktop-0.5.1-windows-x64.msi`](https://github.com/qdmz/dsh-android-app/releases/download/desktop-v0.5.1/DSH-Desktop-0.5.1-windows-x64.msi)（推荐）；或 `-setup.exe` 安装程序、`-portable.zip` 免安装 |
| Ubuntu / Debian / 统信 UOS / 深度 x64 | [`dsh-desktop_0.5.1_amd64.deb`](https://github.com/qdmz/dsh-android-app/releases/download/desktop-v0.5.1/dsh-desktop_0.5.1_amd64.deb) |
| Fedora / RHEL / openSUSE x64 | [`dsh-desktop-0.5.1.x86_64.rpm`](https://github.com/qdmz/dsh-android-app/releases/download/desktop-v0.5.1/dsh-desktop-0.5.1.x86_64.rpm) |
| 其它 Linux x64 | `DSH-Desktop-0.5.1-x86_64.AppImage` 或 `DSH-Desktop-0.5.1-linux-x64.tar.gz`（免安装） |

安装包都内置 Java 运行时；`SHA256SUMS.txt` 可核对下载文件（Linux `sha256sum -c SHA256SUMS.txt --ignore-missing`）。

- **Windows 安装 / 卸载**：双击 `.msi`，默认按当前用户安装、无需管理员；未做代码签名，SmartScreen 提示时点「更多信息 → 仍要运行」。卸载在「设置 → 应用 → 已安装的应用」。数据在 `%APPDATA%\DSH-Desktop`，卸载不删，要彻底清除手动删掉。
- **Linux 安装 / 卸载**：`sudo apt install ./dsh-desktop_0.5.1_amd64.deb`（或 `sudo dnf install ./dsh-desktop-0.5.1.x86_64.rpm`），装到 `/opt/dsh-desktop`，应用菜单里出现 DSH-Desktop；卸载 `sudo apt remove dsh-desktop`（或 `sudo dnf remove dsh-desktop`）。数据在 `~/.config/dsh-desktop`。
- **Linux 中文显示成方块**：装中文字体 `sudo apt install fonts-noto-cjk`（Fedora：`sudo dnf install google-noto-sans-cjk-fonts`）后重开程序。
- **首次配对**：宿主 DSH「移动端」插件面板打开远程控制显示二维码 → 桌面版配对页任选：粘贴 `dshpair://` 邀请文本、「扫描屏幕上的二维码」（截屏识别）、「从图片文件识别」，或把二维码截图拖进窗口。一张码只用一次；桌面版与手机各自配对、互不影响。
- 0.2.0 起：「本地文件」「本地代码」直接浏览 / 搜索这台电脑的目录，可上传到宿主或从宿主下载；「划词入口」读剪贴板发到新对话或存收藏。
- 0.3.0 起：**终端**直接在窗口里（JediTerm，多标签、断线重连回放）；**服务器浏览器**画面直接在窗口里操作（内置 VNC 客户端，地址栏、前进后退、中文输入、复制选中文字）；查看凭据前用 **Windows Hello** 或**桌面版保护密码**验证；扩展包支持**多设备**（Companion 1.0.11，服务器上 `sudo dsh-companion add-device` 生成设备码，桌面版输入即可与手机同时使用）。
- 0.4.0 起：**扩展页与浏览器页直接在窗口里显示**（内嵌 Chromium / JCEF）。Chromium 组件不在安装包里，第一次打开内嵌页时点「下载并启用」才下载（约 150–165 MB，优先国内镜像、SHA-256 校验，解包后约占 460 MB 磁盘）；不下载也可以继续用系统浏览器。浏览器页「公网经 DSH 宿主」开关即时切换线路。已知：窗口上层弹出的菜单 / 对话框可能被网页区盖住。
- 0.5.0 起：弹出菜单 / 对话框不再被内嵌网页区与终端盖住（弹窗用独立顶层窗口，异常时可设环境变量 `DSH_LAYERS=COMPONENT` 回退）；浏览器页有书签、历史、最近访问；终端可调字号；托盘提示显示运行中 / 待处理数，托盘菜单列出最近会话；界面里「手机」统一读作「本机」；协议层 62 项端到端复核通过。
- 0.5.1 起：宿主没有语音识别服务时可用**本机离线识别**（Vosk，免费，首次按需下载引擎约 25 MB + 中文或英文模型约 40 MB，国内镜像优先、SHA-256 校验）；聊天图片发送前按安卓同一套上限**压缩**（另转正 EXIF 方向、保留透明），支持 **Ctrl+V 粘贴截图**；Windows 上本机密钥改由 **DPAPI** 保护（旧数据自动迁移，`DSH_DPAPI=off` 可回退）。
- 与安卓版的差异（平台替代：小组件→托盘提示，选字菜单→剪贴板助手 + 拖放，指纹→Windows Hello / 桌面保护密码，后台服务→托盘，扫码→截图 / 文件识别）与仍缺的功能见 [desktop/PARITY.md](desktop/PARITY.md)。

## 宿主要求

- 电脑 / 服务器上运行 DeepSeek Harness（`@deepseek-ai/dsh`，例如 0.2.3-alpha.3）并安装 **dsh-mobile-plugin**。
- **推荐用 profile 方式启动**（`dsh web …`）。用无头 `node host.js` / `dsh-mobile-plugin` 命令启动时，DSH 没有 profile 上下文，会自动停用**设置服务、插件管理器、热重载**，于是宿主设置、渠道增删改、默认模型、MCP 服务器、插件安装 / 启停都不可用（App 会显示中文修复步骤）。修复：

```bash
npm i -g @deepseek-ai/dsh                          # 与插件同一代
dsh plugin --profile web add dsh-mobile-plugin     # 已装可跳过
dsh web --no-open --port 3080 \
  --patch ~/.dsh/profiles/web/node_modules/dsh-mobile-plugin/cordis.patch.yml \
  --patch ~/.dsh/profiles/web/node_modules/dsh-mobile-plugin/cordis.mobile-host.yml
```

  DSH_HOME 保持原目录，配对与会话都在里面，无需重新配对。若本来就是 `dsh web` 启动，检查 `~/.dsh/profiles/<profile>/cordis.patch.yml` 里是否有把 `settings` / `config-editor` / `plugin-manager` 设成 `disabled: true` 的行。
- **自建渠道的 API Key**：手机协议不传 Key。在电脑的 `~/.dsh/.env`（或自定义 DSH_HOME 下的 `.env`）追加 `OFM_<渠道ID大写>_KEY=sk-…` 后重启 DSH。App 新建渠道时可填 Key 由手机直接获取模型清单，保存后会给出这一行供复制。

## 与电脑配对

1. 电脑上运行 DSH 并启用 **dsh-mobile-plugin**（移动端插件），在插件面板里打开「远程控制」，配好**中转地址**或打开**局域网直连**。
2. 面板上会显示配对二维码（无图形界面的服务器可在终端运行 `dsh-mobile-plugin-pair` 打印二维码与邀请文本）。
3. 手机打开「DSH 移动端」：
   - 点 **扫码配对** 扫二维码；二维码截图在相册里时点 **从相册导入配对码** 选图识别；或
   - 复制 `dshpair://v1?data=…` 邀请文本，粘贴到输入框点「用邀请文本配对」（也可直接点开 `dshpair://` 链接，或从其它 App 分享这段文字给本 App）。
4. 配对成功后自动进入会话列表。一张二维码只能用一次，配好后电脑会自动换票据。

连接方式：二维码里的局域网 / 直连地址优先（同一 Wi-Fi 时最快），服务商 http 线路其次，中转兜底；之后可在「设备与连接」里从宿主刷新线路、手动添加 / 切换 / 探活。

## 安全

- 协议 v2：配对用票据派生的 `pairKey` 加密（HKDF-SHA256 + AES-256-GCM），回包必须解密，**绝不回退明文**；
  之后每条请求都用设备主密钥派生的 up/down/sig 三把密钥加密信封 + HMAC 签名（签的是线上密文），私密参数（路径、搜索词）放进加密头 `X-Dsh-Params`，流式 SSE 与文件分块逐帧加密。
- 中转只做转发：聊天请求与回包都是端到端密文；会话列表、工作区快照在所有已配对设备都支持时也加密，否则可能以明文缓存（内置浏览器流量按契约是 TLS 内的原始字节管道）。
- 设备主密钥与 T1 凭据保存在 **EncryptedSharedPreferences**（Android Keystore 主密钥），不参与云备份。
- 「App 设置 → 加密协议自检」在手机上用宿主测试向量逐字节自检；同一组向量也是 CI 单元测试。
- AI 输出（回复、计划、AI 提交信息、提问、本轮摘要、旁问答案、协作群输出与结论、产物文件）都带 **「AI 生成」** 标识（《人工智能生成合成内容标识办法》/ GB 45438—2025）；复制 AI 内容（按钮或长按选择）时末尾自动附「（内容由 AI 生成）」，代码块的「复制」除外；保存 / 分享的文本类产物开头加一行 AI 生成声明，图片、JSON、压缩包等写不进的在保存 / 分享前提示；导出会话日志前同样提示。请勿删除或篡改标识。
- 建议在宿主上使用已通过国家生成式人工智能服务备案的大模型（如 DeepSeek 官方 API）；App 不内置、不训练模型。
- 投诉举报：邮箱 qdmzhost@gmail.com，或 [GitHub Issues](https://github.com/qdmz/dsh-android-app/issues)（App「设置 → 投诉举报」有入口）；1 个工作日内响应，15 个工作日内处理完毕。

## 功能

**版本要点**

- **v1.0.13**：**多 Agent 协作群** + **Agent 管理** + 全新视觉。「拉一个群」底部弹层（会话列表右上角 / 新会话对话框 / 协作群页）：写目标 → 选「分工做」（lead 拆成 N 份、各做一份、lead 汇总）或「各想各的」（互相看不到，都答完由 lead 合成结论）→ 叫上已启用的 Agent → 每个成员单独设权限（自动编辑 / 每次询问 / 只读）→ 选文件夹 → 开始；「群进度」页每成员一张卡（状态、实时输出、审批「允许 / 拒绝」）、最终结论卡、取消（杀掉整个进程组）。「Agent 管理」页（侧栏 宿主管理）：扫描服务器上的 Claude Code / Codex CLI / Gemini CLI / Qwen Code / OpenCode / Pi / DSH（版本 · 本机 · 命令可用、启用开关、默认权限、跑一句 hello 测试），添加自定义 Agent（任意命令模板，或 OpenAI 兼容 HTTP；密钥存服务器加密库）。需扩展包 1.0.8 的 `--agents` 模块；没装 / 旧版时显示安装 / 升级命令，纯 DSH 也能只叫上 DSH（新建会话）。全部页面换成柔和灰蓝渐变底 + 白色 24dp 圆角卡 + 胶囊 chip / pill + 56dp 主按钮的新视觉（浅色 + 深色）。
- **v1.0.12**：修复 QQ 机器人页在服务器消息通道插件较旧（0.2.0 / 0.2.1）时只剩一句「已加载，但还没配置」、没有二维码和填写框的问题：App 读插件版本与能力位，旧插件直接显示「服务器插件需升级到 0.2.2+」和可复制的升级命令；官方插件已加载时 AppID / AppSecret 表单始终显示；扫码区改为「生成二维码」按钮，失败显示原因与重试；状态词本地化（待配置 / 运行中…）。配套插件 0.2.3 的安装脚本支持 `/opt/dsh-mobile` + `DSH_MOBILE_PROFILE_NODE_MODULES` 布局。
- **v1.0.11**：修复消息通道页在 DSH 跑非 `web` profile（如无头移动宿主的 `mobile`）时报 `service-unknown`、却让人装进 web 的问题：安装命令改为插件 0.2.2 的一键脚本（自动识别 profile），并给出手动命令；探测区分「没加载 / 已加载但没登记 / 加载失败」，认得出 profile 时直接填进命令；插件 standby 时提示是哪个 DSH 进程在跑；文案不再写死 web profile。新增 **QQ 机器人配置页**（官方插件 @tencent-connect/dsh-qqbot，需消息通道插件 0.2.2）：扫码绑定（手机本地画二维码、自动轮询）或手动填 AppID / AppSecret（只写），绑定后可改群聊需 @、流式、访问模式、配对码、解绑，保存后热重载无需重启。
- **v1.0.10**：**消息通道**页——管理 DSH 插件 [dsh-mobile-channels](https://github.com/qdmz/dsh-mobile-channels)：能力探测（没装插件显示安装命令）、通道列表与启停、微信 ClawBot / 飞书 / 企微扫码绑定（本地渲染二维码 + PIN）、各通道配置表单（凭据只写）、配对码与准入、IM 待审批「同意 / 拒绝」、日志、测试推送；通道类型来自插件，新类型自动出现。
- **v1.0.9**：界面重设计——统一的 Material 3 设计系统（靛蓝主色、冷调中性面、亮 / 暗完整色调、语义色、8dp 栅格、16dp 圆角卡片），**深色模式**（「App 设置 → 外观」浅色 / 深色 / 跟随系统，Android 12+ 可选跟随壁纸取色，默认关），聊天气泡 / 代码块 / 工具调用卡片 / 胶囊输入栏，分组侧栏、概览主卡与指标卡、会话状态头像、统一的提示条 / 空状态 / 小标题；「关于」加项目地址与 Star 入口、扩展包说明、渠道插件链接。功能不变。
- **v1.0.8**：热修复「凭据」页「验证后查看」报 USE_BIOMETRIC 权限错误（补权限；生物识别不可用时自动改用锁屏密码确认；Android 9 及以下直接用锁屏确认；未设锁屏时给出明确提示）。
- **v1.0.7**：服务器扩展包 **DSH Mobile Companion**（一条命令按模块装）+ **凭据安全卡** + **连接器**（GitHub / Gmail / Google Drive / 阿里云盘）+ **终端**（经 DSH 加密通道的 PTY）；纯 DSH 环境自动探测并显示安装引导。
- **v1.0.6**：**服务器浏览器**——服务器上常驻有界面 Chromium，手机实时查看 / 点击 / 输入，agent 经 Playwright MCP 操作同一个浏览器。
- **v1.0.5**：内置浏览器重写（分步状态与超时诊断、任意网址、公网「手机直连 / 经 DSH 宿主」两条线路、书签 / 历史 / 页内查找 / 电脑版 UA）。
- **v1.0.4**：修复内置浏览器白屏，失败时显示诊断页；全部页面英文化。
- **v1.0.3**：离线缓存、排队消息编辑 / 撤回 / 改插话、本轮摘要卡、默认模型选择器、宿主语音识别、桌面小组件、旁问 / 团队模式等。

| 模块 | 功能 |
| --- | --- |
| 离线缓存 | 会话列表和每个会话最近 200 条消息按电脑 instanceId 分开存在本机；断网 / 中转断开时显示缓存并标明时间，联网后自动刷新覆盖；记住每个会话的阅读位置；「App 设置 → 离线缓存」查看占用、一键清空；解除配对时自动清掉那台电脑的缓存 |
| 桌面小组件 | 当前电脑连接状态、运行中 / 待处理数量、最近 4 个会话（待审批、运行中优先），点标题打开 App，点会话直接进入；App 在前台时随事件流刷新，后台每 30 分钟或添加时拉一次，连不上就显示缓存 |
| 会话 | 列表（置顶、运行中 / 待审批 / 出错 / 完成标记、事件流即时刷新）、标题 / 目录搜索 + 宿主正文检索、新建（选工作区 / Agent 预设）、重命名、置顶、归档 / 恢复（运行中确认后停止并归档）、清空已归档、分叉、**移动到其它工作区** |
| 聊天 | **排队消息可编辑 / 撤回 / 立即改为插话**（session/queue/update）、发出后行上标「已插话注入当前步 / 已排队」、**本轮结束摘要卡**（改了哪些文件 + 行数 + 点开看 diff、产出文件现在是否还在、做了什么 / 看到了什么 / 没做完的 / 对外发出几次）、**旁问**（不打断主线；插件暂不支持时如实说明）、**团队模式**开关、**语音输入**（优先电脑上的 DSH 识别 voice/transcribe，不可用时用手机系统识别，可在设置里切换）、**后台任务条**（可取消）、过程时间线、SSE 流式输出、过程步骤（实时 live-steps，点开看参数 / 输出 / 文件 diff / 思考）、Markdown（代码高亮、表格、任务列表）、图片消息、交付文件预览、审批卡（允许一次 / 拒绝附理由）、提问卡与计划评审、运行中**排队 / 插话（steer）**、停止、失败重发（clientMessageId 去重）、断线轮询 + 指数退避重连、加载更早消息 |
| 模型 | 会话内切换模型与推理强度（select-model，失败则随下一条消息带上）；**全局默认模型选择器**：运行时在宿主设置里确认默认模型的唯一存放位置，写入后读回校验，对不上自动尝试恢复；确认不了就只读并说明原因（不猜配置） |
| 附件 | 图片（大图自动压缩，超限走分片上传换 uploadId）、**任意文件**分片上传到电脑收件箱后以 `@路径` 提及；上传优先 **v3 二进制分片**，老宿主回落 v2 base64 分片 |
| 子代理 | 列表（模式 / 活动 / 在线）、查看消息、续话（文本 + 图片，按宿主能力）、打断 |
| 会话工具 | 会话统计、可用命令与技能、会话目标、导出会话日志（ZIP 保存到 下载/DSH） |
| 工作区与文件 | 工作区增删改、目录选择器（磁盘根 / 主目录 / 新建文件夹）、文件浏览、文件预览（代码高亮、Markdown、图片）、保存到手机、上传到当前目录、新建 / 重命名 / 删除文件、暂停插件写入项目、收件箱 |
| Git | 状态（暂存 / 未暂存 / 未跟踪 / 冲突）、单文件 diff、暂存 / 取消暂存、提交、**AI 写提交信息**（可选模型）、推送、历史与提交详情、分支切换 / 新建、多仓库切换、**仓库概览**（git/overview）、**GitHub PR**：列表、检查、评论、标为可评审、合并（squash / merge） |
| 插件管理 | 已安装插件（启用 / 停用、说明文档、版本列表与安全更新、卸载、npm 源选择）、运行中模块、**插件市场**搜索与安装（先 inspect 再装，进度轮询、可取消）、按包名 / git 地址安装、移动端插件自身（版本、检查 / 立即更新、自动更新开关、推迟） |
| 概览 | 宿主在线状态、运行中 / 待处理会话、今日 Token 与对话数、宿主缺失模块提醒与修复步骤、快捷入口、多宿主快速切换 |
| 内置浏览器 | 经加密 `/preview` 字节管道（App 内回环代理）打开电脑上的本地端口（如 dev server 5173）或 **DSH 网页版**（一次性登录令牌）；任意网址（端口 / 私网经电脑，公网可选手机直连或经 DSH 宿主 HTTP 代理）、分步状态与超时诊断、空白检测、后退 / 前进 / 刷新 / 停止、书签、历史、页内查找、电脑版 UA、分享 |
| 服务器浏览器 | （需扩展包 `--browser`）服务器上常驻有界面 Chromium：实时画面、点按 / 输入 / 滚动、地址栏、分辨率；一键把 Playwright MCP 加到 DSH，agent 与你共用同一个浏览器和 cookie |
| 凭据 | （需扩展包 `--credentials`；「只存手机」不需要）凭据安全卡：站点 / 账号 / 密码 / TOTP / 备注，三种保存位置（只存手机 / 服务器自用 / 两者并存），Android Keystore 加密 + 生物识别或锁屏验证；agent 经 `fill_login` 在服务器浏览器里登录、看不到密码；「只存手机」的凭据由手机弹窗批准后一次性下发；审批与审计页 |
| 连接器 | （需扩展包 `--connectors`）GitHub、Gmail、Google Drive、阿里云盘：连接、测试、断开、一键加到 DSH；token 只存服务器凭据库 |
| 协作群 | （需扩展包 `--agents`）「拉一个群」：目标、分工做 / 各想各的、叫上谁（已启用 Agent 多选）、各成员权限（自动编辑 / 每次询问 / 只读）、文件夹；群进度页（成员状态与实时输出、方案审批、最终结论、取消）；不在群页时有审批提醒；纯 DSH 时只能叫上 DSH（新建会话） |
| Agent 管理 | （需扩展包 `--agents`）扫描 Claude Code / Codex CLI / Gemini CLI / Qwen Code / OpenCode / Pi / DSH；启用开关、默认权限、测试（hello + 耗时）；自定义 Agent：命令模板（`{prompt}` 作参数或走 stdin，可写 / 只读追加参数、环境变量，敏感值存服务器加密库）或 OpenAI 兼容 HTTP（Base URL / 模型 / API Key） |
| 终端 | （需扩展包 `--terminal`）经 DSH 加密通道的服务器 shell（xterm.js）：多标签、常用键栏、复制粘贴、字号、横屏、断线重连并回放输出，不用开 SSH 端口 |
| 外观 | 浅色 / 深色 / 跟随系统三段切换、Android 12+ 跟随壁纸取色（默认关）、简体中文 / English、屏幕方向、手机单栏 / 平板双栏 |
| 关于 | 版本信息、项目地址（GitHub，欢迎点 Star ⭐）、服务器扩展包说明、渠道插件 [dsh-mobile-channels](https://github.com/qdmz/dsh-mobile-channels) |
| 消息通道 | （需 DSH 插件 dsh-mobile-channels）企业微信 / 飞书 / 微信 ClawBot / 钉钉 / Telegram / QQ 等：通道列表（状态、启用开关、收发计数、待审批角标、微信 24 小时窗口提醒）、添加通道（类型来自插件 /info，新类型自动出现；QQ 跳官方插件安装引导）、扫码绑定（二维码本地渲染、过期自动换码、微信 PIN）、配置表单（凭据只写：只显示「已设置」、留空不改）、准入模式与一次性配对码、IM 待审批同意 / 拒绝（3 秒刷新）+ 最近记录、日志、测试推送、会话（点开进聊天）、删除；没装插件时显示安装命令不报错 |
| MCP 服务器 | 列表、添加 / 编辑（stdio 命令 + 参数 + 环境变量，或 Streamable HTTP 地址 + 请求头）、启停、删除；写宿主 `mcp-manager.servers`，即时生效 |
| 技能 | 列表、渲染查看 SKILL.md、**安装**（网址 / GitHub 目录、zip、粘贴）、编辑、停用（移入回收站）/ 恢复 |
| 模型与渠道 | 渠道列表（自建 / 外部；设置服务缺失时回落只读提供方清单）、**新建 / 编辑 / 删除自建渠道**（协议、Base URL、API Key 输入、宿主代问或手机直取模型清单、勾选模型）、官方内置渠道一键导入、**模型能力配置**（上下文 / 最大输出 / 读图 / 推理档位，可从公开参数库搜索填充）、默认模型等模型相关设置、提供方清单、DeepSeek 账号（只读） |
| 宿主设置 | 全部设置命名空间（含插件设置），按字段元数据画开关 / 点选 / 数字 / 文本，其余字段 JSON 编辑，按路径 set / unset，revision 乐观并发，密钥槽状态 |
| 定时任务 | 列表、暂停 / 恢复、立即运行、删除、运行历史、**任务详情**（schedule/view）、新建 / 编辑（间隔、每天、每周、Cron、指定时刻、延时、RRULE；投递到指定会话 / 新会话），会话内快速创建 |
| Agent 预设与技能 | 预设查看、复制、删除、设为默认；技能列表、查看 / 编辑（revision CAS）、新建、删除、回收站恢复 |
| 设备与连接 | 当前电脑信息、连接线路管理、宿主状态、多台电脑切换、配对另一台、解除配对（吊销凭据）、已配对设备吊销、**中转与局域网配置**（开关、地址、端口、策略、重连、诊断、探测、检查端口、重启边车）、收件箱清理与自动清理、过程播报开关 |
| 其它 | 分享到 App（发到新对话 / 上传到工作区）、平板与横屏双栏 + 侧栏导航、屏幕方向与布局设置、语言切换（简体中文 / English，逐步覆盖）、通知分类开关（审批 / 完成 / 子代理）、App 内更新、用量统计、**接口控制台**（对任意契约端点发加密请求；POST 写操作二次确认、请求体 JSON 实时校验与格式化、可直接粘贴完整路径并自动拆出查询参数）、本地通知（审批 / 提问 / 完成 / 出错）、后台保持连接（前台服务） |

## 纯 DSH 与扩展包（1.0.7+）

**只装 DSH + 移动端插件**（纯 DSH 环境）就能用：配对与多宿主、会话与聊天（流式、审批、排队/插话、附件、语音）、子代理、工作区与文件、Git、插件管理、模型与渠道、MCP 服务器管理、技能与 Agent 预设、宿主设置、定时任务、用量统计、接口控制台、内置浏览器、离线缓存、通知与桌面小组件。

**在 DSH 所在服务器上再装扩展包 DSH Mobile Companion**（`host-tools/companion`，一条命令，按模块选）多出：

| 模块 | App 里多出 | agent 多出 |
|---|---|---|
| `--credentials` | 「凭据」页：凭据安全卡（只存手机 / 服务器自用 / 两者并存，生物识别保护，审批与审计） | `mcp__credentials__list_sites` / `fill_login`（在服务器浏览器里自动登录，看不到密码） |
| `--connectors` | 「连接器」页：GitHub、Gmail、Google Drive、阿里云盘的连接、测试、断开、一键加到 DSH | `mcp__github__*`、`mcp__gmail__*`、`mcp__gdrive__*`、`mcp__aliyundrive__*` |
| `--terminal` | 「终端」页：服务器 shell（多标签、常用键栏、复制粘贴、字号、断线重连），不用开 SSH 端口 | — |
| `--agents`（1.0.8+） | 「Agent 管理」「协作群」页：多 Agent 分工做 / 各想各的、权限与审批 | — |
| `--browser`（需 root） | 「服务器浏览器」页 | `mcp__browser__*`（Playwright） |

```bash
# 全部模块（凭据、连接器、终端、Agent / 协作群、服务器浏览器）
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash -s -- --all
# 已装过、升级并加上 Agent / 协作群（重新运行会保留已装模块、凭据库与配对）
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash -s -- --agents
# 只装某几个模块（全新安装不带参数默认 --credentials --connectors --agents）
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash -s -- --credentials --terminal
# jsDelivr 不通时改用 GitHub
curl -fsSL https://raw.githubusercontent.com/qdmz/dsh-android-app/main/host-tools/companion/install.sh | sudo bash -s -- --all
# 没有 root：纯 Node 模块以当前用户安装（systemd --user 或后台进程）
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | bash -s -- --credentials --connectors --terminal
```

root 安装时协作群里的 agent 以 `--agent-user NAME` 运行（默认 sudo 前的用户；直接 root 运行安装器则为 root），claude / codex / gemini / qwen / opencode / pi / dsh 要能在该用户的 PATH 里找到并已登录。

管理命令 `dsh-companion`（如 `sudo dsh-companion status`、`sudo dsh-companion reset-pairing`）。全部端口只绑 127.0.0.1（hub 8932、终端 8933、root 安装时的 agents 服务 8934），手机经加密预览管道访问；第一次打开相关页面时 App 自动与扩展包配对。插件形态（不需要 root，但凭据库与 agent 同一系统用户、隔离较弱）：DSH 网页版「插件」页按 spec 安装 `github:qdmz/dsh-android-app#path:/host-tools/companion/plugin`。

没装扩展包时，这几页显示「需要安装扩展包」和可复制的安装命令，不报错。纯 Node 的模块也有不需要 root 的 DSH 插件形态。详见 [host-tools/companion/README.md](host-tools/companion/README.md)（含 GitHub / Google OAuth 客户端 / 阿里云盘开放平台的接入步骤、百度网盘可行性）。

## 消息通道插件（dsh-mobile-channels，1.0.10+ App 内管理）

想让企业微信 / 飞书 / 微信 ClawBot / 钉钉 / Telegram / QQ 等聊天软件里的消息进 DSH 会话、回复自动回推，用配套的 DSH 插件 [qdmz/dsh-mobile-channels](https://github.com/qdmz/dsh-mobile-channels)（纯 Node，不需要 root，不改移动端插件）。

**部署**（在 DSH 所在电脑 / 服务器上，以运行 DSH 的普通用户执行，不要 sudo）。插件必须和移动端插件（dsh-mobile-plugin）装在**同一个 DSH profile**——不一定是 `web`：无头移动宿主默认用 `mobile`，桌面版用 `desktop`。一键脚本会自动识别：

```bash
curl -fsSL https://github.com/qdmz/dsh-mobile-channels/releases/latest/download/install.sh | bash
# 然后用你平时启动 DSH 的方式重启它（dsh web / dsh mobile / 移动宿主服务 …）
```

手动安装：先 `ls -d ~/.dsh/profiles/*/node_modules/dsh-mobile-plugin` 查移动端插件在哪个 profile，再 `dsh plugin --profile <名字> add https://github.com/qdmz/dsh-mobile-channels/releases/download/v0.2.3/dsh-mobile-channels-0.2.3.tgz --config.strict-dep-builds=false`。`--config.strict-dep-builds=false` 是为较新 pnpm 装飞书 SDK 依赖时不报 `ERR_PNPM_IGNORED_BUILDS`。守护进程形态、卸载、排错见插件仓库 README。

**App 里**：侧栏「宿主管理 → 消息通道」或概览「消息通道」快捷入口。App 经移动端插件现成的加密转发接口（`POST /api/mobile/v1/extension/data`，服务名 `dsh-mobile-channels`）访问插件管理 API `/api/dsh-channels/v1/*`：

- 外层 `service-unknown`（移动端插件在它所在 profile 里没找到本插件）→ App 再查运行中插件清单：没加载 → 「需要安装消息通道插件」；已加载但没登记（装在别的 profile / 经 --patch 挂载 / 插件 0.2.0）→ 「插件已运行，但没有登记到手机」；加载失败 → 提示看日志。都给出一键脚本命令和手动命令（认得出 profile 时直接填好）。插件登记了但接口 404 → 提示重启 DSH。都不报错。
- QQ 走腾讯官方插件：列表里的「QQ 机器人」卡片进入配置页，扫码或填 AppID / AppSecret 绑定（插件 0.2.2+ 经官方插件自己的配置接口写入，热重载，不用重启）；只有官方插件没被当前 DSH 加载时才显示安装命令；服务器插件早于 0.2.2 时显示升级命令。移动端插件放在 profile 外（如 `/opt/dsh-mobile`，服务 `dsh-host`）时，需要服务带 `DSH_MOBILE_PROFILE_NODE_MODULES=<DSH_HOME>/profiles/<profile>/node_modules`，插件 0.2.3 的安装脚本会检测并给出修复命令。
- 插件 0.2.1 起同机多个 DSH 进程只有一个跑通道，其余 standby：App 显示是哪个进程（pid / profile）在跑。
- 通道类型全部来自插件的 `/info`，插件新增的类型自动出现在「添加通道」里；已知类型（企业微信、飞书、微信 ClawBot、QQ、钉钉、Telegram、元宝）有专属图标与表单，其它类型用通用键值编辑。
- 凭据字段只写：宿主只回「哪些字段已设置」，App 不保存、不回显。
- 插件 0.2.0 起支持钉钉（AppKey / AppSecret / 可选 robotCode）和 Telegram（Bot Token；国内服务器在通道配置里填代理 http / https / socks5 / socks5h，带密码时插件打码为 ***@主机:端口）。
- 改配置、启停、审批等写操作需要这台手机在 DSH 设备管理里有写权限（`files.write`）。

## 服务器浏览器（1.0.6+）

在 DSH 宿主所在的 Linux 服务器上常驻一个有界面的 Chromium：手机「服务器浏览器」页实时查看 / 点击 / 输入（登录、过验证码），DSH agent 经 Playwright MCP 操作**同一个浏览器、同一套 cookie**。所有端口只绑 127.0.0.1，手机经加密预览管道访问。

在服务器上一行安装（Debian/Ubuntu/CentOS/Rocky/Alma/openEuler/EulerOS，x86_64/arm64）：

```bash
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/server-browser/install.sh | sudo bash
# GitHub 备用：curl -fsSL https://raw.githubusercontent.com/qdmz/dsh-android-app/main/host-tools/server-browser/install.sh | sudo bash
# 同时装本机代理（内置浏览器「经 DSH 宿主」线路用）：… | sudo bash -s -- --with-proxy
```

装好后在 App「服务器浏览器」页点「把 Playwright MCP 加到 DSH」（或服务器上 `sudo dsh-browser register-dsh` 后重启 DSH），新会话里 agent 就有 `mcp__browser__*` 工具。管理命令 `dsh-browser status|logs|restart|open|password|resolution|uninstall`。详见 [host-tools/server-browser](host-tools/server-browser/README.md)。

## 契约不支持 / 未实现的部分

**契约本身不支持（App 无法做到）**

- **远程推送**：宿主推送只走 APNs（`push-notify.js`），没有 FCM / 其它 Android 推送通道的 token 上报端点。App 只能在进程存活时（前台，或开启「后台保持连接」前台服务）由事件流驱动本地通知；进程被系统杀掉后收不到提醒。
- **把渠道 API Key 存到电脑**：`channels/*` 明确「鉴权 Key 不经过这里」（`/credentials/set` 只在权限表里登记、0.5.188 仍无实现）。App 里填的 Key 只用于手机直接获取模型清单，保存后提示在电脑 `.env` 里配置 `OFM_<渠道ID>_KEY`。
- **远程开启被停用的宿主模块**：`/plugins` 只读，`/plugin/market/enabled` 依赖插件管理器本身，没有能挂载设置服务的端点；只能在电脑上按上面的步骤改启动方式。
- **MCP 连接状态 / 测试连接**：契约未暴露，只能显示配置状态。技能「停用」用回收站实现（契约无启停开关）。
- **DeepSeek 账号登录 / 充值**：`deepseek-account` 只读投影。
- **v1 六位手输配对码**：契约明确新客户端不应实现，App 只支持扫码 / 粘贴 v2 邀请。
- **压缩响应（`X-Dsh-Accept-Enc: g` / `z` 字段）**：契约标注「待补」，App 不协商压缩。
- 宿主侧只读或刻意不开放的能力：插件 / 宿主内置渠道不可编辑；仅官方内置渠道可导入；PR 合并只支持 squash / merge（不支持 rebase）；推送永不强制、不收分支名。

**契约有、但本版没做专门界面（可在「接口控制台」直接调用）**

- 扩展卡片与扩展市场（`/extension/*`）、宠物包（`/pet/*`）、宿主语音流式识别（`/voice/stream` WebSocket；整段识别已接）、手机控制（`/phone/*`）
- Forge 评审与官方工作树（`/git/forge/*`、`/git/worktree/*`）
- 总管账本（`/supervisor/*`，0.5.188 未注册路由）、换机同步券（`/sync/*`）、历史密钥离线快照
- 会话的 model-option、answer-sources 等细分端点
- **审批「总是允许」规则**（`approval/rules`、`approval/rules/revoke`）：插件 0.5.144 与 0.5.188 都只在权限表里登记，没有注册路由，`approval/respond` 也只接受 `allowed-once` / `rejected`，所以 App 暂不提供「总是允许」，等宿主实现后再接
- **旁问**（`session/side-question`）：插件目前固定回 `side-question-unsupported`（宿主没有「跑一轮不落日志」的能力），App 入口会如实说明
- `/tunnel`、`/p2p/rendezvous` 点对点隧道（App 只走 HTTP 直连 / 中转两条路）、远程电脑（`/remote-computers/*`）

## 构建

```bash
# 协议核心（纯 JVM，可在任何平台跑）：E2EE 向量、配对与信封的 MockWebServer 端到端测试
./gradlew :core:test

# 真宿主联调（可选）：用一张新二维码的邀请文本
DSH_LIVE=1 DSH_PAIR_TEXT='dshpair://v1?data=...' ./gradlew :core:test --tests '*LiveHostTest*'
# 其它端到端测试（*LanTest、PreviewRouteTest、DshCompanionTest.liveHub）需在 core/build/ 放对应 flag 文件且测试宿主在线，否则自动跳过

# Android APK（需要 Android SDK）
./gradlew :app:assembleRelease
```

CI（`.github/workflows/android.yml`）：每次推送跑单元测试并构建 release APK（上传为 Artifact）。
签名密钥取自仓库 Secrets `DSH_KEYSTORE_BASE64`（keystore 的 base64）/ `DSH_KEYSTORE_PASSWORD` / `DSH_KEY_ALIAS` / `DSH_KEY_PASSWORD`；
配置了这 4 个 Secrets 后，推送 `v*` 标签会自动用发布密钥签名并创建 GitHub Release。未配置时 release 构建直接报错，不再回落 debug 签名。

正式发布的 APK 签名证书（SHA-256）：`DF:C4:62:C0:0F:3A:1C:0A:98:DD:C3:29:D9:81:2A:41:BF:F3:4E:16:38:59:CC:8E:CE:BB:6D:7A:BD:73:A0:13`
（CN=DSH Mobile, O=qdmz, C=CN）。CI 在构建后用 `apksigner verify --print-certs` 断言 APK 签名证书指纹必须等于该值，不符（例如 Secrets 里误装了别的 keystore）就 fail 整个 job、不发 Release，避免产出与已装版签名不一致、无法覆盖升级的包。

项目结构：

```
core/   协议核心（Kotlin/JVM）：Bytes、E2ee、Pairing、ApiClient（信封/签名/SSE/分块下载/v3 上传）、Endpoints、Frames、SelfTest
app/    Android 应用：Compose 界面（ui/theme 设计系统、ui/components 共享组件）、EncryptedSharedPreferences 存储、事件流守望与本地通知、前台服务
host-tools/companion       服务器扩展包（凭据 / 连接器 / 终端 / 服务器浏览器），install.sh 一条命令安装
host-tools/server-browser  服务器浏览器（也可单独安装）
```

界面截图（亮 / 暗，示例数据，不连宿主）：

```bash
./gradlew :app:testDebugUnitTest -PdshScreenshots=true --tests '*ScreenshotTest*'   # 输出 app/build/screenshots/*.png
```

CI 的 `Screenshots` 工作流（推送 `ui-*` 分支或手动触发）会跑同一组测试并把 PNG 作为 Artifact 上传。

## 致谢

后端契约来自 WNLUO/dsh-mobile-plugin（MIT）；部分功能思路参考了作者自己的鸿蒙客户端与 DSH 桌面端，仅参考功能设计，未复制其代码。

## 许可

[MIT](LICENSE)（Copyright © 2026 qdmz）。依赖：OkHttp、kotlinx.serialization、Coil、AndroidX、ZXing Android Embedded（Apache-2.0）。
