## DSH 移动端 v1.1.19（versionCode: 38）· 快照/拉取回落扩展 + 稳定性修复

**中文**

- 快照与 Git 拉取：官方移动插件 dsh-mobile-plugin 不带 `/snapshots/*` 与 `/git/pull`，此前没打快照补丁的宿主即使装了 dsh-mobile-devtools 也只显示「宿主版本过旧」。现在移动插件回 404 时自动改走 devtools 扩展（同一套接口），两边都没有才提示安装扩展，并直接给安装命令与「重新检测」。
- 服务器浏览器「控制台 / 网络 / Cookie」：扩展默认连 CDP 9223，本项目服务器浏览器在 9222，连不上时（BROWSER_UNAVAILABLE）说明设 `DSH_BROWSER_CDP=http://127.0.0.1:9222` 后重启 DSH。
- devtools 未安装的降级卡（数据库/代码搜索/项目/依赖/记忆/构建等）补上可复制的安装命令。
- 列表防闪退：Gitee 仓库/PR/Issues、快照列表与对比、本地文件/本地代码的列表 key 加序号，返回重复或缺字段的数据不再因重复 key 崩溃；回滚确认在快照没标签时显示快照 ID。
- 扩展包 Companion 抬版到 1.0.10（Gitee 连接器、GitHub Actions 工具此前未抬版本），连接器页的「需更新 Companion」提示写明 1.0.10+。
- 构建：CI 新增 Kotlin 未闭合注释检查（`scripts/check-kotlin-comments.py`，不需要 JDK，注释里写 `/*` 导致的编译失败已出现三次）；Release 正文与 App 内更新说明只取本版一段，latest.json 自带 publishedAt。

**English**

- Snapshots and Git pull: the official mobile plugin has no `/snapshots/*` or `/git/pull`, so hosts without the snapshot patch showed "host too old" even with dsh-mobile-devtools installed. When the mobile plugin returns 404 the app now switches to the devtools extension (same API); only when neither exists does it ask you to install the extension, with a copyable command and a Check again button.
- Server browser Console / Network / Cookies: the extension defaults to CDP port 9223 while this project's server browser uses 9222; on BROWSER_UNAVAILABLE the app now explains setting `DSH_BROWSER_CDP=http://127.0.0.1:9222` and restarting DSH.
- The "devtools not installed" card (Database / Code search / Project / Dependencies / Memory / Build…) now includes a copyable install command.
- Crash hardening: Gitee repos/PRs/issues, snapshot list and diff, local files and local code lists use index-qualified keys, so duplicate or missing fields no longer crash on duplicate keys; the rollback confirmation shows the snapshot ID when it has no label.
- Companion bumped to 1.0.10 (the Gitee connector and GitHub Actions tools had shipped without a version bump); the Connectors "Update Companion" hint now says 1.0.10+.
- Build: CI checks Kotlin for unclosed comments (`scripts/check-kotlin-comments.py`, no JDK needed — `/*` inside a comment has broken the build three times); the release body and in-app update notes now contain only this version's section, and latest.json carries publishedAt.

## DSH 移动端 v1.1.18（versionCode: 37）· 聊天重试与离线草稿修复

**中文**

- 消息重试沿用首次发送的消息 ID、图片、插话模式和模型选择。只有网络失败的纯文本消息会进入自动重试队列。
- 离线草稿按电脑、会话和父会话隔离。升级前无法确定所属电脑的旧草稿不会自动发送，请展开草稿栏，核对目标后复制到输入框。
- 多个附件逐个准备，全部处理完再允许发送；大图先下采样，减少内存占用。
- 修复 Companion 冷启动时部分连接中断未重试的问题，安装引导对齐 dsh-mobile-devtools 0.3.3。
- 正式版包名仍为 `com.qdmz.dsh`；DSH Debug 是独立测试应用，数据不互通。

**English**

- Retries preserve message IDs, images, steering mode and model selection. Only text-only messages with network failures are queued automatically.
- Drafts are scoped to the host, session and parent session. Older drafts without a known host can be copied into the input field for review, but are never auto-sent.
- Attachments are prepared sequentially before sending. Large images are downsampled before full decoding.
- Fixed retry handling for connections interrupted during Companion startup. Setup instructions now reference dsh-mobile-devtools 0.3.3.
- The release package remains `com.qdmz.dsh`. DSH Debug is a separate test app with separate data.

## DSH 移动端 v1.1.17（versionCode: 36）· 一键克隆 + SSH 密钥 + GitHub Actions 修复

宿主侧配套：需独立扩展 dsh-mobile-devtools 0.3.3（克隆/SSH 接口）与含 github_actions_runs/dispatch 工具的 Companion；旧扩展/旧 Companion 时相关入口会报未装或未连接，不影响其他功能。

Host side: needs dsh-mobile-devtools 0.3.3 (clone/SSH APIs) and a Companion with the github_actions_runs/dispatch tools; with older host pieces those entries report not-installed/not-connected and nothing else breaks.

**中文**

- Gitee 页仓库卡片新增「克隆到工作区」：克隆到宿主机 ~/code/<repo>（SSH 钥匙优先、公开仓 HTTPS），成功显示路径并提示添加工作区；已克隆提示已有路径；私有仓弹窗给公钥（可复制）+ Gitee SSH 设置页入口。
- 新增抽屉「SSH 密钥」页：Gitee/GitHub 各一把宿主机钥匙，生成/公钥复制/指纹/测试连接/打开平台 SSH 设置页；页内可手动填 owner/repo 克隆 GitHub 仓库（GitHub 无仓库列表页）。
- GitHub Actions 查看/触发改走 Companion 本机 MCP（令牌在加密保险库，旧口径读约定文件真机必报未连接，同 Gitee 修复）。

**English**

- Gitee repo cards gain "Clone to workspace": clones into ~/code/<repo> on the host (SSH key first, HTTPS for public repos), shows the path and how to add it as a workspace; already-cloned shows the existing path; private repos pop the public key (copyable) plus a link to Gitee SSH settings.
- New drawer page "SSH keys": one host key each for Gitee/GitHub with generate/copy public key/fingerprint/test connection/open platform SSH settings; manual owner/repo GitHub clone lives on this page (GitHub has no repo list page).
- GitHub Actions view/dispatch now go through the Companion local MCP channel (token in the encrypted vault; the old credential-file path always reported not-connected on a real device — same fix as Gitee).

## DSH 移动端 v1.1.16（versionCode: 35）· 真机反馈修复

宿主侧配套：Gitee 连接器需宿主 Companion 更新到含 Gitee 的版本；快照需宿主快照补丁/插件权限未被每日升级覆盖；构建最近状态需独立扩展 dsh-mobile-devtools 新版（旧扩展本版已兼容不报错）。

Host side: the Gitee connector needs a host Companion build that includes Gitee; snapshots need the host snapshot patch/plugin permissions intact after daily upgrades; build latest-status needs the new dsh-mobile-devtools (this app already tolerates the old extension without erroring).

**中文**

- 连接器：宿主 Companion 过旧不含 Gitee 时补占位卡并提示更新 Companion，不再整行消失。
- 构建：进页拉最近状态不再报「需要 jobId」；输入框改构建类型（auto/android/harmony/maven/node），与扩展白名单 kind 对齐。
- 项目记忆：技能列表 key 唯一化，修同名技能（宿主+工作区两处）点「技能」闪退。
- 快照：工作区正常但快照单独 401 时提示宿主快照补丁/权限被升级覆盖，不再误报设备凭据失效、不用重新配对。

**English**

- Connectors: when the host Companion is too old to include Gitee, show a placeholder card prompting a Companion update instead of hiding the row.
- Build: entering the page no longer errors with "jobId required"; the input is now the build kind (auto/android/harmony/maven/node), matching the extension whitelist.
- Project memory: unique skill list keys fix the crash when the same skill exists in both host and workspace skill roots.
- Snapshots: a snapshot-only 401 while workspaces load now points at the host snapshot patch/permissions being overwritten by an upgrade, instead of wrongly claiming the device credential is invalid.

## DSH 移动端 v1.1.15（versionCode: 34）· 功能补齐一至三期 + Gitee 连接器

**中文**

- 一期第二版：数据库只读查询/CSV 导出、代码搜索、服务器浏览器控制台/网络/Cookie/JS 执行、Git 面板补全与 GitHub Actions（需宿主 dsh-mobile-devtools 0.3.0）。
- 二期：项目信息与编辑器主题、依赖面板、项目记忆/技能、子代理任务、远端构建。
- 三期：本地文件/本地代码、离线草稿自动发送。
- Gitee 连接器：私人令牌存服务器凭据库，仓库/PR/Issues 列表；流水线无公开 OpenAPI 只给跳转。
- 未验项（如实标注）：Gitee 真实令牌待填入后验证、MySQL/PostgreSQL 真服务器未验（SQLite 已验）。
- 升级提示：本版正式签名与 v1.1.4 起一致可覆盖升级；若已装的是 v1.1.1–v1.1.3（debug 签名窗口版），覆盖会报签名不一致，需导出同步码后卸载重装再导入。

**English**

- Phase 1 part 2: read-only database/CSV, code search, server-browser console/network/cookies/JS eval, completed Git panel and GitHub Actions (needs host dsh-mobile-devtools 0.3.0).
- Phase 2: project info and editor themes, dependencies, project memory/skills, subagent tasks, remote build.
- Phase 3: local files/code, offline drafts with auto-send.
- Gitee connector: personal token in the server vault, repos/PRs/issues; pipelines link-out only (no public OpenAPI).
- Not yet verified: Gitee with a real token, MySQL/PostgreSQL against real servers (SQLite verified).
- Upgrade note: signed with the same release certificate as v1.1.4+, installs over it; if you are on v1.1.1–v1.1.3 (debug-signing window), export your sync code, uninstall, install this build, then import.

## DSH 移动端 v1.1.14（versionCode: 33）· 首启语言选择 + 中英双语

**中文**

- 首次启动（未配对、从未选过语言）先出语言选择页再进新手引导：页面双语呈现，简体中文 / English 两选项默认高亮跟随系统语言，也可跟随系统；选定持久化，引导与全界面随即按所选语言。老用户不弹。
- 全界面中英双语（引导/配对/设置/抽屉/全部功能页/报错），设置 → 语言可切换跟随系统 / 简体中文 / English，即时生效，Android 13+ 同步系统按应用语言。
- Git 推送加二次确认：推送前预览分支 → 上游与领先提交数（落后/未提交改动一并提醒），永不强推；非快进 / 远端拒绝 / 无上游 / 认证失败给可照做提示，成功提示推送提交数。
- 新手引导第 4 屏新增独立插件 dsh-mobile-devtools（快照与拉取）说明与安装命令；一键部署脚本新增可选 --with-devtools（Windows -WithDevtools），从 ~/.dsh/packages/ 取 tgz 装进 profile 并核对 bundles 登记；README/新手指南中英同步。

**English**

- First launch (not paired, language never chosen) now shows a bilingual language picker before the getting-started guide: 简体中文 / English with the system-language option highlighted by default, or follow the system. The choice persists and the guide and whole UI follow it; existing users never see it.
- Full Chinese/English UI (guide, pairing, settings, drawer, all feature screens, errors); switch in Settings → Language (Follow system / 简体中文 / English), applied instantly and synced to the system per-app language on Android 13+.
- Git push now asks first: a preview shows branch → upstream and the ahead count (with behind/uncommitted warnings) before pushing; never force-pushes. Non-fast-forward / remote refusal / no upstream / auth failure get actionable messages, and success reports the pushed commit count.
- Guide screen 4 now covers the standalone dsh-mobile-devtools plugin (Snapshots & Pull) with install commands; the one-click scripts gained an optional --with-devtools flag (Windows: -WithDevtools) that installs the tgz from ~/.dsh/packages/ into the profile and verifies the bundles registration; READMEs and beginner guides synced in both languages.

## DSH 移动端 v1.1.13（versionCode: 32）· 工作区快照与回滚 + Git 拉取

**中文**

- 抽屉「工作」组新增「快照」（工作区菜单也可直达）：快照列表（新→旧、自动/手动、时间、文件数）、手动打快照（可加标签）、与当前工作区对比（文件清单 + 点文件看行级 diff）、一键回滚（二次确认；回滚前自动打点，误滚可再滚回；快照后新增文件会被删）。自动快照开关与保留数（1–200，默认开/20）页内可设，手动快照永不自动删。快照存宿主影子 git 仓库，不碰工作区自己的 `.git`，非 git 工作区也能用；自动快照在从手机发送消息前打点。
- Git 页「变更」新增「拉取」：只做 fast-forward、绝不自动合并；脏工作区 / 无上游 / 分叉 / 远端认证失败给中文可照做提示。
- 旧宿主没有快照 / Git 拉取接口时（404）提示「宿主版本过旧」并说明升级方法，不崩溃。

**English**

- New "Snapshots" entry in the drawer's Work group (also in a workspace's menu): snapshot list (newest first, auto/manual, time, file count), manual snapshots (optional label), diff against the current workspace (file list + per-file line diff), one-tap rollback (confirmation; a pre-rollback snapshot is taken automatically so it can be undone; files added since are deleted). Automatic-snapshot switch and keep count (1–200, default on/20) on the page; manual snapshots are never auto-deleted. Snapshots live in a shadow git repo on the host, never touching the workspace's own `.git`, and work for non-git workspaces; automatic snapshots are taken before sending from the phone.
- Pull button on the Git Changes tab: fast-forward only, never an automatic merge; dirty tree / no upstream / diverged / remote auth failure get actionable messages.
- When the host lacks the snapshot / Git pull endpoints (404), the app reports the host version is too old with upgrade guidance instead of crashing.

## DSH 移动端 v1.1.12（versionCode: 31）· 自定义模型/自建渠道保存修复

**中文**

- 新建自建渠道（含手动添加自定义模型、「导入为自建渠道」）此前保存必失败：宿主契约要求新建带 `apiKey`，App 从未发送。现保存时经加密信封把 Key 写入宿主凭据库，新建必填、编辑留空沿用；移除手动配 .env 的引导。

**English**

- Creating a custom channel (including manually added custom models and "Import as custom channel") always failed to save: the host contract requires `apiKey` on create and the app never sent it. The key is now written to the host credential vault via the encrypted envelope; required for new channels, blank keeps the current key when editing; the manual .env guide is removed.

## DSH 移动端 v1.1.11（versionCode: 30）· 安全与合规修复（审查整改）

**中文**

- **release 签名**：没有正式密钥时 release 构建直接报错，不再回落 debug 签名（避免产出能装但升不了级的包）；CI 正式签名路径不变。
- **扩展页**：WebView 改经 WebViewAssetLoader 虚拟 https 源加载（每扩展一个子域名、源隔离），关闭 allowFileAccess / allowContentAccess，跳出本扩展源的导航拦截；bridge 的 fetch 只允许访问本扩展自己的 service（slug 或安装清单声明的 service），访问其它服务的请求直接回绝。v1.1.11 之前装的扩展重新安装一次可刷新 service 白名单。
- **明文 HTTP 收紧**：去掉清单 `usesCleartextTraffic` 全放行。系统网络安全配置表达不了局域网地址段（CIDR）与配对时才知道的宿主地址，改由代码层校验：宿主连接只允许 https 任意主机、http 仅私网/本机/内网名或配对二维码与已配对会话登记的候选地址；公网明文地址不发请求。局域网 IP、https 域名配对不受影响；内置浏览器里用户自己输入的 http 网址仍可打开。
- **更新校验**：APK 的 SHA-256 固定从 api.github.com 的 Release 资产 digest 获取，不再从第三方镜像取 .sha256 校验文件或 latest.json 里的 sha256；取不到校验值就中止下载，绝不无校验安装。下载线路镜像仍可用来下 APK 本体。
- **隐私政策**：新增 docs/privacy-policy.md（中英双语，覆盖相机/麦克风/通知/生物识别/配对数据/端到端加密/不收集不出售，与鸿蒙共用同一口径），关于页（抽屉「关于」与设置）加入口。
- **lint**：release lint 的 Error 级问题拦截构建，CI 新增 lintRelease。
- **双语**：划词入口「发送到 DSH」标签走字符串资源中英双语（界面文案此前已全部走双语机制，本版复核确认）。
- **许可**：仓库补齐 LICENSE 文件（MIT，Copyright © 2026 qdmz），与 README 既有 MIT 声明一致。
- 暂缓（后续版本）：商店分渠道包、specialUse 前台服务的 Play 声明、security-crypto 迁移。

**English**

- **Release signing**: without the release key a release build now fails outright instead of falling back to the debug key; CI release signing is unchanged.
- **Extensions**: the WebView loads through a WebViewAssetLoader virtual HTTPS origin (one subdomain per extension), with allowFileAccess / allowContentAccess off and off-origin navigation blocked; bridge fetch may only reach the extension's own service (slug or catalog-declared), other targets are refused. Reinstall extensions installed before v1.1.11 once to refresh their service allowlist.
- **Cleartext HTTP tightened**: the blanket `usesCleartextTraffic` flag is removed. The system network security config cannot express LAN ranges (CIDR) or hosts known only at pairing time, so enforcement moved to code: HTTPS anywhere, HTTP only to private/local/intranet hosts or candidates registered by the pairing QR / paired session; public cleartext is never requested. LAN-IP and HTTPS-domain pairing are unaffected; http URLs you type into the built-in browser still open.
- **Update verification**: the APK SHA-256 comes only from the api.github.com release asset digest — never from a mirror's .sha256 file or a mirrored latest.json. If no checksum can be fetched the download aborts; mirrors may still serve the APK itself.
- **Privacy policy**: new docs/privacy-policy.md (Chinese/English; camera/microphone/notifications/biometrics/pairing data/E2EE/no collection or sale; same wording as HarmonyOS), linked from About.
- **Lint**: Error-severity release lint issues block the build; CI runs lintRelease.
- **i18n**: the "Send to DSH" clip-entry label now uses bilingual string resources (UI copy already went through the bilingual mechanism; re-verified this release).
- **License**: added the LICENSE file (MIT, Copyright © 2026 qdmz), matching the existing MIT declaration in the README.
- Deferred: store channel builds, the specialUse foreground-service Play declaration, security-crypto migration.

## DSH 移动端 v1.1.10（versionCode: 29）· DeepSeek 账号余额显示修复

**中文**

- 「模型与渠道 → DeepSeek 账号」充值/赠送余额此前直接显示宿主原始十进制字符串（`¥0E-16`、`¥1.00000000`），现统一格式化为保留 2 位的货币金额（`¥0.00`、`¥1.00`）。

**English**

- Topped-up / granted balances on "Models & channels → DeepSeek account" showed the host's raw decimal string (`¥0E-16`, `¥1.00000000`); now formatted as currency with 2 decimals (`¥0.00`, `¥1.00`).

## DSH 移动端 v1.1.9（versionCode: 28）· 抽屉新增「关于」入口

**中文**

- 左侧抽屉「其它」组在「App 设置」之后新增「关于」（与鸿蒙抽屉同位置），点开是独立关于页：版本 / 协议、新手引导重看、GitHub Star、服务器扩展包说明、渠道插件、投诉举报与 AI 内容标识说明。此前关于内容只在设置页里。设置页「关于」组保留，两处共用同一份内容。

**English**

- The drawer's "More" group now has an "About" entry after "App settings" (same spot as the HarmonyOS drawer), opening a dedicated About screen (version / protocol, getting-started replay, GitHub star, companion guide, channels plugin, complaints & reports, AI-content-label notice). Previously this only lived inside Settings; the Settings group stays and both share the same content.

## DSH 移动端 v1.1.8（versionCode: 27）· 扩展包服务没运行时自动唤醒（配合扩展包 companion 1.0.9）

**中文**

- **进入依赖服务器扩展包的页面先探测、没回应先唤醒**：Agent 管理、协作群（列表 / 新建 / 详情）、凭据、连接器、终端、服务器浏览器统一在共享探测层处理——连 localhost:8932（服务器浏览器 6080）遇到「端口没服务 / 零字节关闭 / 在跑但不回话」时，不再直接提示未安装，而是显示「正在唤醒服务…」，先调宿主上的唤醒接口（装了扩展包插件形态时，经移动端插件的 extension/data），并按 0.5→3 秒退避重试约 13 秒（扩展包 1.0.9 的 systemd socket 激活 / 冷启动需要一点时间）；等待时可点「不等了」。
- **文案按判断来**：唤醒器确认这台宿主既没有一键安装包、插件形态也没在跑，才说「未安装」；这台手机认领过扩展包（或唤醒器看到了安装配置）则说「服务器扩展包没有在运行」；判断不了的说「可能未安装或未运行」。
- **说明页新增「尝试拉起」按钮**与服务器端命令：`dsh-companion up`（不需要 root）、`sudo systemctl start dsh-companion.socket dsh-companion.service`、`dsh-companion doctor`，以及升级到会自动拉起的扩展包的命令（重新运行安装命令，保留模块、数据与手机配对）。服务器浏览器页对应 `sudo systemctl start dsh-browser-web.socket dsh-browser.target`。「在跑但不回话」页也有「尝试拉起」。复制诊断里带上重试次数与唤醒结果。
- 后台的凭据审批轮询不触发唤醒（只在你打开这些页面时才唤醒）。
- **服务器端（扩展包 1.0.9，重新运行安装命令即可升级）**：systemd socket 激活（8932 / 8933 / 8934 / 6080，连上即拉起）、`Restart=always`、看门狗定时器（挂死自动重启）、非 root 时 linger / cron 兜底、新命令 `dsh-companion up | doctor`、插件形态兼作唤醒器。详见 host-tools/companion/CHANGELOG.md。

**English**

- **Extension pages probe first and wake the service instead of saying "not installed"**: Agents, Groups (list / new / detail), Credentials, Connectors, Terminal and Server browser share one probe layer. When localhost:8932 (6080 for the server browser) has no service, closes with zero bytes, or accepts but never answers, the app shows "Waking the service…", calls the host's wake endpoint (when the companion plugin form is installed, through the mobile plugin's extension/data) and retries with 0.5→3 s back-off for about 13 seconds (companion 1.0.9 socket activation / cold start needs a moment). "Stop waiting" skips the wait.
- **Wording follows what is known**: "not installed" only when the waker confirms there is neither a one-line install nor a running plugin form; "isn't running" when this phone has claimed the companion before (or the waker sees an install); otherwise "may not be installed or running".
- **"Try to start it" button** on the help page plus server commands: `dsh-companion up` (no root), `sudo systemctl start dsh-companion.socket dsh-companion.service`, `dsh-companion doctor`, and the upgrade command (re-run the installer; modules, data and phone pairing are kept). Server browser: `sudo systemctl start dsh-browser-web.socket dsh-browser.target`. The "running but not answering" page has the button too. Copy diagnostics now includes retries and the wake result.
- The background credential-approval poller never triggers a wake-up.
- **Server side (companion 1.0.9 — re-run the installer to upgrade)**: systemd socket activation (8932 / 8933 / 8934 / 6080), `Restart=always`, watchdog timer, linger / cron fallback for non-root, new `dsh-companion up | doctor`, plugin form doubles as a waker. See host-tools/companion/CHANGELOG.md.

## DSH 移动端 v1.1.7（versionCode: 26）· AI 生成内容标识与投诉举报（上架合规，与鸿蒙 1.1.1 对齐）

**中文**

- **AI 生成标识补全**：本轮摘要卡、旁问答案、协作群成员输出、产物文件页新增「AI 生成」标签（回复、计划、提问、AI 提交信息、群结论原已有）。
- **复制带标识**：复制 AI 回复、旁问答案、群结论，以及在 AI 正文里长按选择复制，剪贴板末尾自动附「（内容由 AI 生成）」（英文界面「(AI-generated)」）；收藏 AI 回复同样带标识；代码块的「复制」不加，免得粘进终端多一行。
- **保存 / 分享产物**：Markdown、纯文本、代码、HTML、SVG 等能写注释的文本文件，在开头加一行 AI 生成声明（保留 BOM、#!、<?xml、<!DOCTYPE 在最前，重复不叠加）；图片、JSON、CSV、压缩包等写不进的，保存 / 分享前弹窗提示，确认后才继续。「导出会话日志」（ZIP）前同样提示。
- **已备案模型提示**：配对页与默认模型卡片提示「建议在宿主上使用已通过国家生成式人工智能服务备案的大模型（如 DeepSeek 官方 API）」。
- **设置 → 投诉举报**：举报邮箱 qdmzhost@gmail.com（点按复制）、GitHub Issues、AI 内容标识说明与受理时限。
- README「安全」一节补充 AI 标识、举报方式，并把「中转看不到内容」改准确（聊天为密文；会话列表 / 工作区快照在所有配对设备都支持时也加密，否则可能明文缓存）。

**English**

- **AI labels completed**: run summary card, side-question answers, agent-group member outputs and the artifact screen now show the "AI-generated" tag (replies, plans, questions, AI commit messages and group conclusions already did).
- **Copy carries the label**: copying AI replies, side-question answers, group conclusions, or long-press copying inside AI text appends "(AI-generated)" ("（内容由 AI 生成）" in Chinese); favorited AI replies carry it too; code-block copy is left unmarked.
- **Save / share artifacts**: text files that allow comments (Markdown, plain text, code, HTML, SVG, …) get an AI-generated notice line at the top (BOM, #!, <?xml, <!DOCTYPE stay first; never duplicated); images, JSON, CSV, archives and the like show a notice before saving/sharing. Exporting a session log (ZIP) shows the same notice.
- **Filed-model hint** on the pairing page and the default-model card.
- **Settings → Complaints & reports**: email (tap to copy), GitHub Issues, AI label notes and response times.
- README security section: AI labels, how to report, and a more precise relay statement.

## DSH 移动端 v1.1.6（versionCode: 25）· 扩展包「可能未安装」提示、换机同步、关于页精简

**中文**

- **扩展包各页零字节关闭时优先提示「可能未安装或未运行」**：凭据、连接器、终端、Agent 管理、服务器浏览器在部分中转线路上，目标端口没服务时宿主的 502 失败页会被中转丢掉，表现为管道建立后零字节关闭。现在（经对照端口 1 确认线路送不回失败页时）显示「服务器扩展包可能未安装或未运行」+ 安装命令（`--all`；服务器浏览器页 `--browser`）+「已安装？systemctl status dsh-companion / dsh-browser.target」+ 最后才提中转截断，并带复制诊断；对照证明线路正常时提示「在运行但没有回应」+ status / restart 命令；对照管道建不起来仍按线路故障。管道故障文案不再写「不是扩展包的问题」。
- **换机同步**：配对页扫到（或从相册导入）旧手机的换机同步码时，不再报「这不是 DSH 配对二维码」，直接转到「换机同步」并提示一键导入；未配对的新手机也能进换机同步（配对页新增入口）；页面写清只迁移偏好、不迁移配对和凭据，新手机仍需扫电脑上的配对码。导出格式 v2，导入兼容鸿蒙 1.1.0（带重复顶层字段）与更早的扁平格式。
- **关于**：版本一行（`v1.1.6 (25) · 安卓版`），协议另起一行小字；长说明精简为一行提示。
- **一台电脑可配对多部手机**：新手引导配对屏与新手指南写明，可在电脑端设备列表单独解绑。

**English**

- **Extension pages: zero-byte closes now say "may not be installed or running" first.** On some relays the host's 502 "no service" page is dropped, so a missing service shows up as a pipe that opens and closes with no bytes. When a control pipe to port 1 confirms the route can't deliver the failure page, the app shows "The server extension may not be installed or running" with the install command (`--all`; `--browser` on the server browser page), then "Already installed? systemctl status dsh-companion / dsh-browser.target", and only then the relay-truncation note, with Copy diagnostics. If the control proves the route works it shows "running but not answering" with status/restart commands; if the control pipe fails it stays a channel fault.
- **Device sync**: scanning (or album-importing) an old phone's device-sync code on the pairing page opens Device sync with a one-tap import instead of "not a DSH pairing QR code"; unpaired phones can open Device sync (new link on the pairing page); the page explains it moves preferences only, not pairings or credentials. Export format v2; import accepts HarmonyOS 1.1.0 (duplicated top-level fields) and older flat formats.
- **About**: version on one line (`v1.1.6 (25) · Android`), protocol on a smaller second line; the long blurb is now one short notice.
- **One computer can pair several phones** — stated in the guide's pairing screen and the beginner guide.

## DSH 移动端 v1.1.5（versionCode: 24）· 新手引导写明「必须先装移动端插件」

**中文**

- 新手引导第 2 屏明确写出：手机要连接，电脑上的 DSH 必须装 DSH 官方移动端插件 **dsh-mobile-plugin**（作者 WNLUO，[github.com/WNLUO/dsh-mobile-plugin](https://github.com/WNLUO/dsh-mobile-plugin)），一键脚本会自动装好；可直接打开插件主页。
- 新增「已经装好 DSH？只需装插件」：`dsh plugin --profile web add dsh-mobile-plugin` → 停掉旧进程后 `dsh web` 以 profile 方式重启（插件作为 profile bundle 自动加载）；无图形界面服务器用 `~/.dsh/profiles/web/node_modules/.bin/dsh-mobile-plugin-pair` 打印配对二维码（插件装在 profile 里，短命令默认不在 PATH）。每条命令带复制按钮。
- 新手指南 docs/beginner-guide（中英）与一键脚本结束提示同步更新。

**English**

- Getting-started screen 2 now states that DSH on the computer must have the official DSH mobile plugin **dsh-mobile-plugin** (by WNLUO, [github.com/WNLUO/dsh-mobile-plugin](https://github.com/WNLUO/dsh-mobile-plugin)) for the phone to connect; the one-line scripts install it automatically.
- New "Already have DSH? Just add the plugin" section: `dsh plugin --profile web add dsh-mobile-plugin`, then restart with `dsh web` (the plugin loads as a profile bundle); on headless servers print the pairing QR with `~/.dsh/profiles/web/node_modules/.bin/dsh-mobile-plugin-pair` (not on PATH by default). Every command has a copy button.
- Beginner guide (zh/en) and the install script's closing hints updated to match.

## DSH 移动端 v1.1.4（versionCode: 23）· 新用户欢迎引导 + 改为正式签名

> ⚠️ **本版起改为正式签名**（证书 SHA-256 DF:C4:62:C0:…:A0:13）。从 1.1.x 升级需要**先卸载旧版再安装一次**，之后**需要重新配对**电脑（电脑端数据不受影响）；此后的版本都能直接覆盖升级。

**中文**

- **新手引导**：首次启动（还没配对、也没看过）显示 4 屏引导，可跳过，底部圆点 + 下一步：① DSH 是什么、手机端能做什么；② 在电脑/服务器安装 DSH 与移动端插件——Linux/macOS 与 Windows 一键命令（带复制按钮，jsDelivr / GitHub 备用），说明必须用 profile 方式运行（dsh web）；③ 连接配对：电脑打开配对二维码 → 手机扫码或从相册导入截图，局域网/中转说明，常见报错（配对码过期就刷新二维码）；④ 可选：服务器扩展包 DSH Mobile Companion 与消息通道插件能多出什么，安装命令折叠。最后一屏「开始配对」直接进配对页。
- 设置 → 关于、配对页都能重看「新手引导」。中英双语，亮暗模式。
- 一键部署脚本 install-linux.sh 支持 macOS（Homebrew 装 Node 22；systemd/扩展包仅 Linux），支持 `curl … | bash` 一行运行；Windows 给出一行命令。

**English**

> ⚠️ **Release signing from this version** (cert SHA-256 DF:C4:62:C0:…:A0:13). Upgrading from 1.1.x requires **uninstalling the old app once** and **pairing again** (host data is untouched); later versions upgrade in place.

- **Getting started guide**: on first launch (not paired, not seen before) a skippable 4-screen guide with page dots + Next: what DSH is; installing DSH + the mobile plugin (one-line Linux/macOS and Windows commands with copy buttons, jsDelivr/GitHub fallback, run with a profile via `dsh web`); pairing (QR scan or album import, LAN vs relay, common errors); optional server companion and message-channels plugin. The last screen's "Start pairing" opens the pairing page.
- Replay it from Settings → About or the pairing page. Chinese/English, light/dark.
- install-linux.sh now supports macOS and `curl … | bash`; a one-line Windows command is provided.

## DSH 移动端 v1.1.3（versionCode: 22）· 扩展包「未安装」与「线路故障」分开提示 + 导航回概览

**中文**

- **扩展包页不再满屏红错**：终端、凭据、连接器、服务器浏览器、Agent 管理、协作群在服务器没装扩展包时，显示中性的「服务器上还没有扩展包」说明，安装命令收进可折叠区；只有宿主明确回「这个端口没有服务」才算未安装。
- **线路故障单独说明**：加密预览管道（/preview，WebSocket）没建立时提示是中转/网络问题（附 nginx WebSocket 配置要点），不再当成「没装」；管道通了但端口不回 HTTP 时，自动用对照端口判断是「中转截断了宿主的回包」还是「扩展包卡住」，分别给出说明与 dsh-companion status / restart 命令；「复制诊断」带上分类、线路与管道统计。
- 修复：经管道读到 App 自己写的管道失败页（502）时，被误判成「扩展包未安装」。
- **导航**：配对 / 切换宿主后默认进入「概览」；抽屉与快捷入口切换顶层页时只保留「概览 → 目标页」（相当于 popUpTo 概览 + launchSingleTop），返回键回到概览；同一页不重复压栈；被压栈打开的顶层页（如从内置浏览器进服务器浏览器、从概览进设备）左上角显示返回。
- 无参数入口兜底：缺会话 ID 的会话 / 子代理入口不再进栈，会话产物缺 ID 时转到全局「产物文件」；会话产物页在聊天缓存不在时自己拉消息，不再误显示「没有产物」，并加刷新按钮。
- 深色模式：用量热力图选中框改用主题前景色（原为固定黑色，深色下看不见）。
- 关于页：显示 versionCode、包名与协议说明。

**English**

- Companion pages (terminal, credentials, connectors, server browser, agents, groups) now show a neutral "not installed" state with collapsible install commands instead of a full-screen red error; only the host's explicit "nothing on this port" page counts as not installed.
- Pipe/relay failures are reported separately (WebSocket hint for relays); an empty pipe response is cross-checked against a control port to tell "relay truncates the host's reply" from "companion not answering". Fixed the app's own pipe-error page being mistaken for "not installed".
- Navigation: Overview is the start page after pairing/switching hosts; top-level switches keep only Overview → target (popUpTo + singleTop), Back returns to Overview. Guards for entries without a session ID; session artifacts load messages themselves. Dark-mode heatmap ring fix; About shows versionCode.

## DSH 移动端 v1.1.2（versionCode: 21）· 相册导入配对码 + 新手指南/一键部署

**中文**

- 配对页新增「从相册导入配对码」：二维码截图在相册时选图识别直接配对；换机同步页可从相册导入同步码。
- 收藏导出/导入、保存到下载目录文件打不开时明确报错（修空指针）。
- 新增新手使用指南 docs/beginner-guide.md（中英）与 scripts/install-linux.sh、scripts/install-windows.ps1 一键部署（幂等）。

**English**

- Import pairing code from album (QR screenshot); device-sync album import too. Clear errors instead of NPEs on unopenable files. Beginner guide (zh/en) + idempotent Linux/Windows one-click deploy scripts.

## DSH 移动端 v1.1.1（versionCode: 20）· 导航统一

**中文**

- 左侧抽屉菜单统一显示全部功能：新增「产物文件」「划词入口」，扩展页/收藏/换机同步同组可见；新功能页顶栏补菜单按钮。
- 首页快捷入口补齐：扩展页、收藏、产物文件、协作群、Agent 管理、换机同步、划词入口、接口控制台、设备、Agent 预设。
- 新增「产物文件」全局页：聚合最近会话交付的 mp4/html/图片/文档，点开预览；「划词入口」说明页：其它 App 选字「发送到 DSH」用法。
- 签名：固定 debug keystore，今后 CI 包签名一致可覆盖升级。注意与 v1.1.0 的临时 debug 签名不同，本次需卸载重装一次（配对需重配）。

**English**

- Unified navigation: drawer + home shortcuts now include Extensions, Favorites, Artifacts, Groups, Agents, Device sync, Clip help, API console, Devices and Presets; new global Artifacts page and Clip-to-DSH help page. Fixed debug keystore for consistent CI signing (one reinstall needed from v1.1.0).

## DSH 移动端 v1.1.0（versionCode: 19）· 扩展页 + 收藏库 + 划词 + 换机同步 + 产物文件管理

**中文**

- **扩展页宿主**：侧栏「扩展页」从宿主拉扩展清单，整包下载（sha256 核对）到手机后 WebView 打开，bridge 支持 fetch 代取/close/toast，主题跟随 App。
- **收藏离线内容库**：消息星标收藏、标签/备注、全文搜索、导出/导入备份，离线可用。
- **划词入口**：其它 App 划词「发送到 DSH」发新对话或存收藏。
- **换机同步**：偏好二维码导出/扫码导入（不含凭据）；一次性同步券申领。
- **产物文件管理**：对话产物（mp4/html/图片/文档等）文件卡片点开预览/播放/下载/分享；「会话产物文件」汇总列表；拉取失败明确报错。

**English**

- Extension host, offline favorites library (FTS search, backup export/import), ProcessText clip entry, device-sync QR + one-time ticket, and artifact file cards with in-app preview/playback/download.

## DSH 移动端 v1.0.13（versionCode: 18）· 多 Agent 协作群 + Agent 管理 + 全新视觉 / Multi-agent groups, Agents page and a new look

**中文**

同一密钥签名，可直接覆盖安装 1.0.x。协作群与 Agent 管理需要服务器扩展包 DSH Mobile Companion **1.0.8** 的 `--agents` 模块：

```bash
# 已装过扩展包：升级并加上 Agent / 协作群（保留已装模块、凭据库与配对）
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash -s -- --agents
# 全新安装（默认 凭据 + 连接器 + Agent / 协作群）；全部模块用 -s -- --all；无 root 把 sudo bash 换成 bash
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash
```

- **拉一个群**（底部弹层，从会话列表右上角、新会话对话框、协作群页、Agent 管理页打开）：写目标 → 选「分工做」（lead 把目标拆成 N 份、成员各做一份、lead 汇总）或「各想各的」（互相看不到，都答完由 lead 合成一个结论）→ 叫上谁（已启用的 Agent 多选）→ 各成员权限（自动编辑 / 每次询问 / 只读）→ 在哪个文件夹（DSH 工作区或手填路径）→ 开始。
- **群进度页**：每个成员一张卡（状态、耗时、分到的子任务、实时输出可展开）、「每次询问」的成员先给出只读方案，App 弹审批「允许 / 拒绝」（不在该页时也会提醒）、最终结论卡（Markdown、复制）、取消（服务器杀掉整个进程组）。侧栏新增「协作群」列表。
- **Agent 管理页**（侧栏 宿主管理）：扫描服务器上的 Claude Code、Codex CLI、Gemini CLI、Qwen Code、OpenCode、Pi、DSH（版本 · 本机 · 命令可用）、启用开关、默认权限、「跑一句 hello」测试（耗时 + 输出）；添加自定义 Agent：任意命令模板（`{prompt}` 作参数或走 stdin、可写 / 只读追加参数、环境变量，敏感值存服务器加密库）或 OpenAI 兼容 HTTP（Base URL / 模型 / API Key）。
- **扩展包缺失或旧版**：这几页显示安装 / 升级命令（可复制），不报错；纯 DSH 时「拉一个群」只能叫上 DSH——会新建一个 DSH 会话并把目标作为第一条消息。
- **全新视觉**（浅色 + 深色）：柔和灰蓝渐变底、白色 24dp 圆角卡（深色 #1E2430）、胶囊 chip 与行尾 pill 下拉、二选一大卡、全宽 56dp 主按钮、灰色分节标题、28dp 底部弹层，靛蓝 #4A5BD4 + 琥珀点缀；所有页面随设计系统一起换皮。
- 服务器扩展包 1.0.8：新 `agents` 模块（纯 Node，无新依赖）；root 安装时 agent 以 `--agent-user`（默认 sudo 前的用户）单独运行于 127.0.0.1:8934，hub 用共享密钥转发；重新运行安装器会保留已装模块；修复 root 安装时 systemd `EnvironmentFile` 覆盖终端服务模块设置的问题（模块改用命令行参数）。

**English**

Signed with the same key; installs over any 1.0.x. Groups and the Agents page need the companion server package **1.0.8** with the `--agents` module:

```bash
# already installed: upgrade and add agents/groups (keeps installed modules, vault and pairing)
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash -s -- --agents
```

- **Start a group** (bottom sheet from the Sessions top bar, the New-session dialog, Groups and Agents): goal → *Split the work* (the lead splits it into N parts, each member does one, the lead sums up) or *Each answers* (members can't see each other; the lead merges one conclusion) → who joins (enabled agents) → per-member permission (auto edit / ask each time / read-only) → folder → Start.
- **Group page**: a card per member (status, time, sub-task, expandable live output); "ask" members first propose a read-only plan and the app asks you to Allow / Reject (with a reminder when you're elsewhere); the final conclusion (Markdown, copy); Cancel kills the whole process group on the server. New *Groups* list in the drawer.
- **Agents page** (drawer → Host): scans the server for Claude Code, Codex CLI, Gemini CLI, Qwen Code, OpenCode, Pi and DSH (version · local · command available), enable switch, default permission, a "hello" test with latency; add custom agents — any command template (`{prompt}` as an argument or via stdin, extra write / read-only args, env vars with secrets in the server vault) or an OpenAI-compatible HTTP endpoint.
- **Companion missing or old**: these pages show copy-ready install / upgrade commands instead of errors; on plain DSH, *Start a group* can only bring DSH — it opens a new DSH session with the goal as the first message.
- **New look** (light + dark): soft blue-grey gradient background, white 24dp cards (#1E2430 in dark), pill chips and pill dropdowns, two-choice cards, full-width 56dp primary buttons, grey section headers, 28dp bottom sheets, indigo #4A5BD4 with amber accents — applied across every screen through the design system.
- Companion 1.0.8: new pure-Node `agents` module; root installs run agents as `--agent-user` (default: the user before sudo) on 127.0.0.1:8934 behind the hub with a shared secret; re-running the installer keeps installed modules; fixes systemd `EnvironmentFile` overriding the terminal unit's module setting on root installs (modules now passed as arguments).

## DSH 移动端 v1.0.12（versionCode: 17）· QQ 机器人页修复：旧服务器插件给出升级提示，二维码 / 填写框始终可见 / QQ bot page fix

**中文**

修复真机反馈：QQ 机器人页只显示「已加载，但还没配置 AppID / AppSecret」和帮助链接，没有二维码也没有 AppID / AppSecret 填写框，状态写着原始的 `needs-config`。同一密钥签名，可直接覆盖安装 1.0.x。
- **根因**：服务器上的消息通道插件还是 0.2.0（QQ 配置接口从 0.2.2 才有）。旧插件把 `/integrations/qqbot/status` 当成通用的集成详情回答（没有 `configurable` 字段），1.0.11 把它当成「不可配置」，于是只剩一句提示，二维码和表单都被藏起来了，也没说要升级。
- **升级提示**：App 先读插件 `/info` 的版本号和能力位（插件 0.2.3 起带 `qqbot-config`），旧插件（或升级后没重启 DSH）直接显示「服务器插件需升级到 0.2.2+」、当前版本和可一键复制的升级命令 `curl -fsSL https://github.com/qdmz/dsh-mobile-channels/releases/latest/download/install.sh | bash`，并提示重启（如 `sudo systemctl restart dsh-host`）；消息通道列表里的 QQ 卡片也标「需升级插件」。
- **表单始终可见**：官方 QQ 插件已加载时，AppID / AppSecret 填写框一直显示（旧插件时显示但禁用，注明升级后可用）。
- **扫码区**：没有二维码时显示「生成二维码」按钮，而不是无限转圈；生成失败就地显示错误原文和「重试」；官方插件配置接口没响应时显示具体原因和「重试」，不再静默隐藏。
- **状态本地化**：`needs-config` → 待配置，`active` → 运行中，另有待扫码 / 保存中 / 绑定失败 / 加载中等，不再显示原始英文状态词。
- 配套服务器插件 [dsh-mobile-channels 0.2.3](https://github.com/qdmz/dsh-mobile-channels/releases/tag/v0.2.3)：安装脚本支持移动端插件放在 profile 外（如 `/opt/dsh-mobile`、服务 `dsh-host`）的布局——读取服务的 `DSH_MOBILE_PROFILE_NODE_MODULES` / `DSH_HOME` 装进对应 profile，没设该变量时打印 systemd 修复命令，可重复执行。
- 截图测试新增「需升级」「生成二维码」「接口出错」三种状态（浅色 / 深色）。

**English**

Fixes a device report: the QQ bot page showed only "loaded, but AppID / AppSecret not configured" and help links — no QR code, no AppID / AppSecret form — with the raw status `needs-config`. Signed with the same key; installs over any 1.0.x.
- **Root cause**: the server still ran channels plugin 0.2.0 (the QQ config API arrived in 0.2.2). The old plugin answered `/integrations/qqbot/status` with the generic integration detail (no `configurable`), which 1.0.11 read as "not configurable", hiding the QR code and form without saying an upgrade was needed.
- **Upgrade prompt**: the app reads the plugin's `/info` version and feature flags (`qqbot-config` from 0.2.3); for an old plugin (or DSH not restarted after upgrading) it shows "server plugin needs 0.2.2+", the current version and a copyable upgrade command, plus the restart hint (e.g. `sudo systemctl restart dsh-host`); the QQ card in the channel list says "Upgrade plugin".
- **Form always visible** once the official QQ plugin is loaded (disabled with a note while the server plugin is too old).
- **QR section**: a "Generate QR code" button instead of an endless spinner; failures show the actual error with Retry; if the official plugin's config API doesn't answer, the reason and Retry are shown instead of hiding everything.
- **Localized states**: needs setup / running / waiting for scan / saving / binding failed / loading instead of raw status words.
- Companion server plugin [dsh-mobile-channels 0.2.3](https://github.com/qdmz/dsh-mobile-channels/releases/tag/v0.2.3): the installer handles a mobile plugin living outside a profile (e.g. `/opt/dsh-mobile`, unit `dsh-host`) — it reads the service's `DSH_MOBILE_PROFILE_NODE_MODULES` / `DSH_HOME`, installs into that profile, prints a systemd fix when the variable is missing, and is idempotent.
- Screenshot tests add the "upgrade needed", "generate QR" and "API error" states (light / dark).

## DSH 移动端 v1.0.11（versionCode: 16）· 消息通道探测修复 + QQ 机器人配置 / Message-channel probe fix + QQ bot setup

**中文**

修复真机反馈：DSH 用 `mobile` 等非 `web` profile 运行时，消息通道页报 `HTTP 404 · service-unknown 没有登记这个服务：dsh-mobile-channels`，而页面上的命令和提示却要求装进 web profile。同一密钥签名，可直接覆盖安装 1.0.x。
- **根因**：移动端插件只在它自己所在 profile 的 `node_modules` 里登记第三方插件的服务；1.0.10 显示的命令固定 `--profile web`，装错了地方。
- **安装命令**改为插件 [dsh-mobile-channels 0.2.2](https://github.com/qdmz/dsh-mobile-channels/releases/tag/v0.2.2) 的一键脚本 `curl -fsSL https://github.com/qdmz/dsh-mobile-channels/releases/latest/download/install.sh | bash`（始终取插件最新 Release，当前为 0.2.2），脚本自动找出装了移动端插件的 profile 和正在运行的 profile；另给「查 profile」与手动安装命令。
- **探测更细**：`service-unknown` 时再查宿主运行中插件清单，区分「没加载」「已加载但没登记」「加载失败」三种，标题、说明和探测结果各不相同；能从移动端插件的模块路径认出 profile 时直接填进手动命令。
- **单实例提示**：插件 0.2.1 在同机多个 DSH 进程中只让一个跑通道，其余 standby；App 顶部提示是哪个进程（pid / profile）在跑。
- **QQ 机器人配置页**（需插件 0.2.2）：「消息通道」列表里的「QQ 机器人」卡片或「添加通道 → QQ」进入。官方插件已加载但未绑定时不再只给安装命令，而是：**扫码绑定**（二维码在手机本地画出，用手机 QQ 扫码确认即自动创建并绑定机器人，3 秒自动刷新状态）或**手动填 AppID / AppSecret**（只写，保存后不显示）；绑定后显示 AppID 与连接状态（在线 / 连接失败原因），可改群聊需 @、私聊流式、显示工具结果、忙时排队 / 插话、私聊 / 群聊 / 斜杠命令访问模式，生成主人 / 私聊 / 群配对码，更换凭据或解绑；附 QQ 开放平台（q.qq.com）创建机器人与沙箱配置步骤。保存后官方插件自动热重载，无需重启 DSH；官方插件装在 web 或 mobile profile 都行，只有没被当前 DSH 加载时才显示安装命令。
- 文案：不再写「插件必须装在 web profile」，改为「要和移动端插件装在同一个 profile（无头移动宿主用 mobile，桌面版用 desktop）」；「插件说明」按钮改为直达插件 README 的「排错」。
- 开发：core 端到端 / 真宿主测试统一由 LiveGate 把关——局域网测试宿主需 flag 且宿主在线、经中转的真宿主需 `DSH_LIVE=1`，遗留 flag 不再导致本地测试失败；更新过时的安装命令单测。

**English**

Fixes a device report: when DSH runs a profile other than `web` (e.g. `mobile`), the Message channels screen showed `HTTP 404 · service-unknown … dsh-mobile-channels` while its command and hint said to install into the web profile. Signed with the same key; installs over any 1.0.x.
- **Root cause**: the mobile plugin only registers third-party services from its own profile's `node_modules`; 1.0.10's command was hard-coded to `--profile web`.
- **Install command** is now the [dsh-mobile-channels 0.2.2](https://github.com/qdmz/dsh-mobile-channels/releases/tag/v0.2.2) script `curl -fsSL https://github.com/qdmz/dsh-mobile-channels/releases/latest/download/install.sh | bash` (always the plugin's latest release, currently 0.2.2), which finds the profile(s) holding the mobile plugin and the running profile; a find-the-profile command and a manual command are shown too.
- **Finer probe**: on `service-unknown` the app checks the host's running plugin list and tells "not loaded", "loaded but not registered" and "failed to load" apart; when the mobile plugin's module path reveals the profile, it is filled into the manual command.
- **Single-instance notice**: plugin 0.2.1 lets only one DSH process per machine run the channels; the app shows which one (pid / profile) when this host is on standby.
- **QQ bot page** (needs plugin 0.2.2), from the *QQ bot* card in the channel list or *Add channel → QQ*. When the official plugin is loaded but unbound you now get **QR binding** (drawn on the phone; scan and confirm with mobile QQ to create and bind a bot; status refreshes every 3 s) or a **manual AppID / AppSecret form** (write-only) instead of install commands; once bound it shows the AppID and connection state (online / failure reason) and lets you change @mention in groups, DM streaming, tool results, queue / interrupt, access modes for DMs / groups / slash commands, issue owner / DM / group pair codes, replace credentials or unbind; includes the QQ open platform (q.qq.com) bot and sandbox steps. The plugin hot-reloads after saving, no DSH restart; it works whether the official plugin lives in web or mobile — install commands only appear when the running DSH hasn't loaded it.
- Wording: no more "must be in the web profile"; it now says "same profile as the mobile plugin (mobile for the headless host, desktop for the desktop app)"; the docs button opens the plugin README's troubleshooting section.
- Dev: core end-to-end / live-host tests are now gated by LiveGate — LAN test hosts need their flag and a reachable host, relay hosts need `DSH_LIVE=1`, so leftover flags no longer fail local runs; the stale install-command unit test was updated.

## DSH 移动端 v1.0.10（versionCode: 15）· 消息通道 / Message channels

**中文**

新增「消息通道」页，在手机上管理 DSH 插件 [dsh-mobile-channels](https://github.com/qdmz/dsh-mobile-channels)（企业微信 / 飞书 / 微信 ClawBot / 钉钉 / Telegram / QQ 等聊天软件的消息进 DSH 会话，回复自动回推）。同一密钥签名，可直接覆盖安装 1.0.x。
- **入口**：侧栏「宿主管理 → 消息通道」，概览页快捷入口「消息通道」。
- **能力探测**：没装插件时显示「需要安装消息通道插件」和可一键复制的安装命令（`dsh plugin --profile web add …dsh-mobile-channels-0.2.0.tgz --config.strict-dep-builds=false`），不报错；插件已登记但接口没响应时提示重启 DSH。
- **通道列表**：每个通道的类型图标、状态（在线 / 重连中 / 需要登录 / 出错…）、启用开关、收发计数、会话数、待审批角标；微信 24 小时窗口过期提醒。
- **通用设计**：通道类型全部来自插件的 /info，插件新增的类型（如钉钉、Telegram）自动出现；企业微信、飞书、微信 ClawBot、QQ、钉钉、Telegram、元宝有专属图标和配置表单，不认识的类型用通用键值编辑。
- **扫码绑定**：微信 ClawBot / 飞书 / 企业微信扫码，二维码在手机本地渲染，过期自动换码；微信需要时输入手机上显示的数字（PIN）。
- **钉钉 / Telegram（插件 0.2.0）**：钉钉 AppKey / AppSecret / 可选 robotCode；Telegram Bot Token、代理（http / https / socks5 / socks5h，可带账号密码，插件打码显示为 ***@主机:端口）、消息格式；Telegram 详情显示 @用户名、隐私模式与当前代理；测试推送可选 userId / chatId / openId。
- **配置表单**：凭据字段只写——只显示「已设置」，留空不修改，App 不保存、宿主也不回传明文；保存后通道自动重连。
- **谁可以对话**：配对码 / 白名单 / 所有人 / 关闭，一键生成 8 位一次性配对码。
- **待审批**：IM 会话里需要审批的工具调用列在这里，「同意 / 拒绝」，3 秒自动刷新，并显示最近已处理记录。
- **日志与测试推送**：增量日志（凭据已打码）、每个通道最近日志、测试推送、会话列表（点开进入 App 聊天页）、删除通道、QQ 官方插件安装引导。
- 全部请求经移动端插件现成的加密转发接口 `extension/data`，不改移动端插件；改配置 / 审批需要这台手机有写权限（files.write），没有时给出明确提示。
- 截图测试新增消息通道页（浅色 / 深色）。

**English**

A new **Message channels** screen manages the DSH plugin [dsh-mobile-channels](https://github.com/qdmz/dsh-mobile-channels) (bring WeCom / Feishu / WeChat ClawBot / DingTalk / Telegram / QQ messages into DSH sessions, with replies pushed back). Signed with the same key; installs over any 1.0.x.
- **Entry points**: drawer *Host → Message channels* and the *IM channels* shortcut on the overview.
- **Capability probe**: without the plugin the screen shows "Channels plugin required" with a copyable install command — no error; if the plugin is registered but its API doesn't answer, it asks you to restart DSH.
- **Channel list**: type icon, status (online / reconnecting / needs login / error…), enable switch, in/out counters, sessions, pending-approval badge; WeChat 24-hour window warning.
- **Generic by design**: channel types come from the plugin's /info, so new ones (e.g. DingTalk, Telegram) appear automatically; WeCom, Feishu, WeChat ClawBot, QQ, DingTalk, Telegram and Yuanbao get their own icon and form, unknown types get a key/value editor.
- **QR binding** for WeChat ClawBot / Feishu / WeCom, rendered locally and refreshed when it expires; enter the PIN shown on the phone when WeChat asks.
- **DingTalk / Telegram (plugin 0.2.0)**: DingTalk AppKey / AppSecret / optional robotCode; Telegram bot token, proxy (http / https / socks5 / socks5h, credentials allowed and shown masked as ***@host:port) and message format; the Telegram detail shows @username, privacy mode and the active proxy; test send lets you pick userId / chatId / openId.
- **Config forms** with write-only credentials (shown only as "set", blank keeps the old value; neither the app nor the host ever shows them); the channel reconnects after saving.
- **Who can talk**: pair code / allowlist / anyone / off, plus one-time 8-digit pair codes.
- **Approvals**: tool calls awaiting approval from IM sessions, with Approve / Reject, auto-refresh every 3 s, and recent decisions.
- **Logs & test send**: incremental logs (credentials masked), per-channel recent logs, test push, sessions (open in the app's chat), delete channel, install guide for the official QQ plugin.
- Everything goes through the mobile plugin's existing encrypted `extension/data` route — no change to the mobile plugin. Changing settings or approving needs write permission (files.write) on this phone; the app says so clearly when it's missing.
- Screenshot tests now cover the message-channel screens (light / dark).

## DSH 移动端 v1.0.9（versionCode: 14）· 界面重设计 / UI redesign

**中文**

根据「界面 UI 不美观」的反馈，整体重做了视觉，**功能与协议不变**，同一密钥签名可直接覆盖安装 1.0.x。
- **统一设计系统**：沉静的靛蓝主色 + 冷调中性面，亮 / 暗两套完整的 Material 3 色调角色（五级 surfaceContainer 色调高度）；成功 / 警告 / 提示 / 错误语义色亮暗各一套；8dp 间距栅格、卡片 16dp 圆角、统一字号阶梯。
- **深色模式**：「App 设置 → 外观」三段切换 **浅色 / 深色 / 跟随系统**；Android 12+ 可选「跟随壁纸取色」（默认关）。手动深浅与系统相反时，状态栏 / 导航栏图标颜色也跟着变。旧版的「动态取色」设置会自动迁移。
- **共享组件重做**，所有页面一起受益：顶栏（滚动时出现色调层）、分组小标题、卡片（浅色白底细描边 / 深色色调底）、提示条（信息 / 成功 / 警告 / 错误带图标）、空状态（图标 + 标题 + 说明）、状态药丸、错误卡、命令框。
- **聊天**：用户气泡主色填充、助手带头像；代码块带语言标题栏与「复制」；工具调用改为带状态的小卡片；过程清单卡片化；系统行居中分隔；输入栏改为圆角胶囊（附件、语音在框内，右侧圆形发送 / 停止）。
- **导航与首页**：侧栏分组（工作 / 宿主管理 / 其它）、品牌头部与当前电脑；概览页渐变主卡、彩色指标卡、快捷入口卡片；会话列表左侧状态头像（运行中 / 待处理 / 出错）、目录行、状态标签；平板双栏未选会话时显示空状态。
- **设置**：分组卡片化；「关于」新增项目地址（觉得好用？去 GitHub 点个 Star ⭐）、服务器扩展包说明、渠道插件 dsh-mobile-channels 链接，点按用浏览器打开。
- 启动窗口背景与页面同色，Android 12+ 启动画面使用品牌色图标底；应用图标换成新主色。
- 开发：新增 Robolectric + Roborazzi 截图测试（`./gradlew :app:testDebugUnitTest -PdshScreenshots=true`），README 截图由它生成（亮 / 暗）。

**English**

A visual overhaul in response to "the UI isn't pretty". **No functional or protocol changes**; signed with the same key, installs over any 1.0.x.
- **One design system**: calm indigo primary on cool neutral surfaces, complete Material 3 light and dark schemes with tonal surface containers, semantic success / warning / info / error colors for both modes, 8dp spacing grid, 16dp card corners and a single type scale.
- **Dark mode**: App settings → Appearance has a **Light / Dark / System** switch; Android 12+ can optionally use wallpaper colors (off by default). Status / navigation bar icons follow the app theme. The old "dynamic" setting migrates automatically.
- **Shared components rebuilt** so every screen benefits: top bars (tonal when scrolled), section headers, cards, info / success / warning / error banners with icons, empty states with icon and text, status pills, error cards, command boxes.
- **Chat**: filled user bubbles, assistant avatar, code blocks with a language header and Copy button, tool calls as status cards, card-style step list, centered system lines, and a pill-shaped input bar with a round send / stop button.
- **Navigation & home**: grouped drawer with a brand header and the current computer; overview hero card, colored stat cards and a shortcut grid; session rows with status avatars, folder line and status tags; an empty state in the tablet two-pane view.
- **Settings**: grouped cards; About now links to the project (Like it? Star it on GitHub ⭐), the server companion guide and the dsh-mobile-channels plugin.
- Launch window matches the app background; Android 12+ splash uses the brand icon background; launcher icon uses the new primary color.
- Dev: Robolectric + Roborazzi screenshot tests (`./gradlew :app:testDebugUnitTest -PdshScreenshots=true`); README screenshots are generated by them (light and dark).

## DSH 移动端 v1.0.8（versionCode: 13）

热修复：「凭据」页点「验证后查看」报 “Must have USE_BIOMETRIC permission…”。
- 清单补上 `android.permission.USE_BIOMETRIC`（1.0.7 漏加，系统 BiometricPrompt 直接抛 SecurityException）。
- 验证更稳：生物识别调不起来（任何异常、硬件不可用、没录指纹/人脸、被锁定、厂商 ROM 不支持）时自动改用系统锁屏密码确认；Android 9 及以下直接用锁屏密码确认；手机没设锁屏时提示「请先在系统设置里设置锁屏密码/指纹」，不再显示原始异常文本。
- 影响范围：凭据页进入/查看/编辑、凭据审批弹窗（「批准」）。连接器与终端不需要生物识别，不受影响。
- 同一密钥签名，可直接覆盖安装 1.0.x。

## DSH 移动端 v1.0.7（versionCode: 12）

**服务器扩展包 DSH Mobile Companion（host-tools/companion）**
- 一条命令按模块安装：`--credentials`（凭据库 + 凭据 MCP）、`--connectors`（连接器 MCP）、`--terminal`（终端）、`--browser`（服务器浏览器，即原 host-tools/server-browser，原安装命令照常可用）、`--all`：
  `curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash -s -- --all`
  不带参数默认装凭据 + 连接器；没有 root 时纯 Node 模块可用 `| bash -s -- …` 以当前用户安装。管理命令 `dsh-companion`。全部端口只绑 127.0.0.1。
- 纯 Node 模块同时提供 DSH 插件形态（不需要 root）：DSH 网页版「插件」页按 spec `github:qdmz/dsh-android-app#path:/host-tools/companion/plugin` 安装。
- App 做能力探测：只装 DSH + 移动端插件时核心功能照常，「凭据 / 连接器 / 终端 / 服务器浏览器」页显示「需要安装扩展包」和可复制的安装命令，不报错、不白屏。

**凭据安全卡（「凭据」页）**
- 站点、用户名、密码、可选 TOTP 密钥（显示当前验证码）、备注；每条可选「只存手机 / 服务器自用 / 两者并存」。手机端用 Android Keystore 加密存储，进入页面与查看/编辑需生物识别或设备锁。
- 服务器端凭据库 AES-256-GCM 加密，密钥只在服务器本地（0600），没有任何读取密码的接口。
- 给 agent 的 MCP（一键加到 DSH，服务器名 credentials）：`list_sites` 只返回域名和用户名；`fill_login(site)` 经 CDP 在服务器浏览器当前页填用户名、密码和 TOTP 码并提交，只在域名匹配的页面填写，密码不进 agent 上下文和日志。
- 「只存手机」的凭据：agent 请求时 App（前台任意页面）弹窗显示站点、账号和用途，验证后经端到端加密管道一次性下发（只发 6 位验证码，不发 TOTP 密钥），服务器不落盘；「审批」页可集中处理。
- 「审计」页：服务器与本机的记录（时间、站点、用途、结果），不含秘密。

**连接器（「连接器」页）**
- GitHub（token）、Gmail 与 Google Drive（自建 OAuth 客户端；在服务器浏览器授权或手机浏览器授权后粘贴回跳地址）、阿里云盘（开放平台扫码授权或粘贴 refresh token）：状态、连接、测试、断开、一键加到 DSH。token / refresh token 只存服务器凭据库。百度网盘本版不做，README 记录了可行性。

**终端（「终端」页，经 DSH 通道）**
- 扩展包 `--terminal` 在 127.0.0.1:8933 起 PTY 服务，App 经加密预览管道连接，xterm.js 渲染；多标签、常用键栏（Esc、Tab、Ctrl、Alt、方向键、|、/、~、Home/End、翻页、^C 等）、复制粘贴、字号调整、横屏、断线自动重连（服务器会话保留 10 分钟并回放输出）。
- 手机直连 SSH（方式 B）未在本版实现，下一版做。

**验证情况**
- 沙箱：凭据库加解密、配对、list_sites 不泄露密码、fill_login 对自建 127.0.0.1 登录页（用户名 + 密码 + TOTP 两步）经 CDP 自动登录成功（服务器自用与手机批准两种）、钓鱼域名拒填；GitHub 连接器只读调用（get_me、get_repository、get_file_contents、list_commits）；Gmail 授权地址生成；阿里云盘到授权前一步；终端 PTY 回显、重连回放、伪造票据被拒；安装脚本非 root 实装与 root 桩干跑；插件形态在 DSH 0.2.3-alpha 里加载，并用 MCP 官方 SDK 客户端连通。
- 未验证：手机真机上的全部新页面、真实服务器的 systemd 安装、Google/阿里云盘真实授权与文件操作、阿里云盘分享接口、DSH 网页版「插件」页安装流程、中转线路。

用同一签名证书，可直接覆盖安装 1.0.x（App 内「检查更新」即可升级）。AI 生成的内容均带「AI 生成」标识。

---

## DSH Mobile v1.0.8 (versionCode: 13)

Hotfix: tapping "Verify to open" on Credentials showed "Must have USE_BIOMETRIC permission…".
- Adds the missing `android.permission.USE_BIOMETRIC` to the manifest.
- More robust verification: if the biometric prompt can't run (any exception, no hardware, nothing enrolled, locked out, vendor ROM quirks) it falls back to the system screen-lock confirmation; Android 9 and below use the screen-lock confirmation directly; with no screen lock set, a clear "set a screen lock in Settings" message is shown instead of raw exception text.
- Affects: opening/viewing/editing Credentials and the credential approval pop-up. Connectors and Terminal don't use biometrics.
- Same signing key; installs over any 1.0.x.

## DSH Mobile v1.0.7 (versionCode: 12)

**Server package: DSH Mobile Companion (host-tools/companion)**
- One command, pick modules: `--credentials` (vault + credentials MCP), `--connectors` (connector MCPs), `--terminal`, `--browser` (the server browser, i.e. host-tools/server-browser — its old command still works), `--all`:
  `curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash -s -- --all`
  No arguments = credentials + connectors; without root, the pure-Node modules install for your user with `| bash -s -- …`. Manage with `dsh-companion`. Every port binds to 127.0.0.1.
- The pure-Node modules also ship as a no-root DSH plugin: install by spec `github:qdmz/dsh-android-app#path:/host-tools/companion/plugin` from DSH web's Plugins page.
- Capability detection: with only DSH + the mobile plugin the core features work as before, and the Credentials / Connectors / Terminal / Server browser pages show "needs the companion package" with copy-ready commands — no errors, no blank pages.

**Credential vault (Credentials page)**
- Site, username, password, optional TOTP secret (shows the current code), note; each entry is "phone only", "server" or "both". On the phone it's Android Keystore-encrypted, and opening the page or viewing/editing needs biometrics or the screen lock.
- Server vault: AES-256-GCM, key kept locally on the server (0600); no endpoint ever returns a password.
- Agent MCP (one tap to add, server name credentials): `list_sites` returns domains and usernames only; `fill_login(site)` fills username, password and TOTP code in the server browser over CDP and submits — only on pages of that domain, never exposing the password to the agent or logs.
- Phone-only entries: when the agent asks, the app (any page, in the foreground) shows site, account and purpose; after verification the password goes once over the end-to-end encrypted channel (only the 6-digit code, never the TOTP secret) and is never stored on the server. An Approvals tab lists pending requests.
- Audit tab: server and phone records (time, site, purpose, result), no secrets.

**Connectors (Connectors page)**
- GitHub (token), Gmail and Google Drive (your own OAuth client; authorize in the server browser, or in the phone browser and paste the redirect address), Aliyun Drive (Open Platform QR login or a pasted refresh token): status, connect, test, disconnect, add to DSH. Tokens live only in the server vault. Baidu Netdisk isn't in this release; the README records its feasibility.

**Terminal (Terminal page, over the DSH channel)**
- The companion's `--terminal` runs a PTY service on 127.0.0.1:8933; the app connects through the encrypted preview channel and renders with xterm.js. Tabs, key bar (Esc, Tab, Ctrl, Alt, arrows, |, /, ~, Home/End, PgUp/PgDn, ^C…), copy/paste, font size, landscape, auto-reconnect (server sessions survive 10 minutes and replay output).
- Direct SSH from the phone (option B) is not in this release; planned next.

**Verification**
- Sandbox: vault encryption, pairing, list_sites without passwords, fill_login against a local 127.0.0.1 login page (username + password + TOTP, two steps) over CDP in both server and phone-approval modes, refusal on a foreign domain; GitHub read-only calls (get_me, get_repository, get_file_contents, list_commits); Gmail consent URL; Aliyun Drive up to the step before authorization; terminal echo, reconnect replay and forged-ticket rejection; non-root real install and root stubbed dry run of the installer; the plugin form loaded in DSH 0.2.3-alpha and reached with the official MCP SDK client.
- Not verified: all new pages on a real phone, a real systemd install on a server, real Google / Aliyun Drive authorization and file operations, the Aliyun share endpoint, installing via DSH web's Plugins page, relay routes.

Signed with the same certificate; installs over any 1.0.x (or use "Check for updates" in the app). AI-generated content is labeled.

## DSH 桌面版 0.1.0（desktop-v0.1.0，Windows / Linux）· 首个桌面版

发布页：https://github.com/qdmz/dsh-android-app/releases/tag/desktop-v0.1.0 （非 Latest；安卓 Latest 不受影响）。

- 平台：Windows 10/11 x64（.msi 安装包、.exe 安装程序、免安装 .zip）；Linux x64（.deb、.rpm、AppImage、免安装 .tar.gz）。均内置 Java 运行时，无需另装 Java。
- 配对：粘贴 `dshpair://` 邀请文本；「扫描屏幕上的二维码」（截屏识别，配对码显示在本机或另一块屏上时可用）；「从图片文件识别」配对码截图；也可以把配对码图片直接拖进窗口。
- 多宿主切换、设备与连接管理、解绑。
- 会话列表与聊天：流式回复、工具审批 / 提问回答、排队与插话、停止、图片与文件附件（分片上传）、产物下载与预览（网页 / 音视频交给系统程序打开）、导出会话日志；把文件拖进窗口可发到新对话或上传到工作区。
- 宿主管理：插件、模型渠道与默认模型、宿主设置、定时任务、工作区与文件、Git、子代理、MCP、技能、Agent 预设、消息通道、Agent 管理与协作群、凭据（本机确认框代替指纹）、连接器、用量统计、接口控制台、快照、数据库、代码搜索、项目信息、依赖、项目记忆、子代理任务、远端构建、Gitee、SSH 密钥、收藏、换机同步。
- 设置：主题跟随系统 / 亮 / 暗、中文 / English、通知开关、关窗后留在托盘保持连接（「后台保持连接」）。
- 通知：会话需要审批 / 回答、完成、出错时弹系统托盘通知。
- 检查更新：只读桌面版自己的 Release（`desktop-v*`），按系统下载对应安装包并用 GitHub API 提供的 SHA-256 校验。
- 本机存储：凭据与宿主密钥以 AES-256-GCM 加密存放在用户目录（Windows `%APPDATA%\DSH-Desktop`，Linux `~/.config/dsh-desktop`），密钥文件仅当前用户可读。
- 浏览器（端口映射）：把宿主上的端口 / DSH 网页版经加密预览通道映射到本机 localhost，用系统浏览器打开；可映射宿主 HTTP 代理供系统浏览器经宿主上网。
- 服务器浏览器（扩展包 server-browser）与终端（扩展包终端模块）：状态、唤醒、加到 DSH 同安卓；查看页 / 终端页映射到本机后在系统浏览器打开。
- 扩展页：下载与 sha256 校验同安卓；页面由本机 127.0.0.1 上每个扩展独立端口的小服务提供，在系统浏览器打开，bridge（fetch / toast / close / chat.draft）白名单与路径校验同安卓。
- 单实例：程序已在运行（含关窗留在托盘）时再启动会直接调出原窗口。
- 打包后自检：`DSH-Desktop --self-test <文件>`（协议向量、加密存储、二维码、扩展页服务、离屏渲染），CI 在两个平台的安装产物上都跑。
- 暂未提供（后续版本）：本地文件 / 本地代码（直接浏览本机目录）。
- 不适用、已略过：桌面小组件、划词「发送到 DSH」、屏幕方向、壁纸取色；语音输入只支持由宿主识别。

## DSH 桌面版 0.2.0（desktop-v0.2.0，Windows / Linux）· 本地文件与本地代码

发布页：https://github.com/qdmz/dsh-android-app/releases/tag/desktop-v0.2.0 （非 Latest；安卓 Latest 不受影响）。

- 本地文件：直接浏览这台电脑的目录——主目录、桌面 / 文档 / 下载、磁盘根（Windows 各盘符，Linux `/`），以及「添加常用目录…」加进来的目录（可移除，不删文件）。可新建文件 / 文件夹、改名、删除、编辑文本文件（2 MB 以内）、上传到宿主工作区（分片上传）、从宿主下载到当前目录、复制路径；任一目录可直接「在此目录搜代码」。
- 本地代码：在本机目录里全文搜索（跳过 .git / node_modules / build 等；最多扫 2000 个文件、单文件 1 MB、200 条结果），带行号预览、编辑保存、上传到宿主。
- 「划词入口」改为桌面说明：读剪贴板文字一键发到新对话或存收藏（带「划词」标签）；也可把选中的文字 / 文件拖进窗口。
- 新手引导、关于页、消息通道测试消息改为桌面版文案（关于页显示「DSH 桌面版 · 桌面版（Windows / Linux）」）。
- 凭据等页面发起的本机确认框：离开页面时自动撤掉，不再残留到其它页面。
- 打包后自检加「local-files」一步（建 / 列 / 读 / 改名 / 删）。
- 逐页离屏渲染检查（连 LAN 测试宿主）：概览、会话 / 聊天、工作区与文件、Git、快照、数据库、代码搜索、项目信息 / 依赖 / 记忆、子代理与任务、远端构建、Gitee、SSH 密钥、插件、模型渠道、宿主设置、定时任务（含新建）、Agent 预设、设备与连接、接口控制台、设置、关于、自检、配对、用量、凭据、连接器、终端、消息通道 / QQ 机器人、Agent 管理、协作群、扩展页、收藏、换机同步、产物文件、划词入口、新手引导、浏览器、服务器浏览器、MCP、技能——均能打开、无崩溃；宿主缺扩展时显示安装说明。
- 共享源码：安卓「本地文件」的 SAF 读写拆到 `LocalFilesIo.kt`，界面文件两端共用；新增 `AppFlavor`（安卓 / 桌面各一份）承载少量平台文案。安卓界面与行为不变。

## DSH 桌面版 0.3.0（desktop-v0.3.0，Windows / Linux）· 内置终端、内置服务器浏览器画面、本机验证、扩展包多设备

发布页：https://github.com/qdmz/dsh-android-app/releases/tag/desktop-v0.3.0 （非 Latest；安卓 Latest 不受影响）。

- **内置终端**：终端页不再交给系统浏览器，直接在窗口里用 JediTerm 3.53（JetBrains 的纯 Java 终端组件）显示，经扩展包终端模块的 WebSocket、走 DSH 加密通道，不开 SSH 端口。支持多个标签页（新建 / 切换 / 关闭并结束会话）、窗口缩放时同步终端尺寸、断线后重新连接并回放之前的输出；同一会话在别处（另一个窗口或浏览器）打开时提示「在别处打开了」。系统浏览器保留为工具条上的备用按钮。
- **服务器浏览器内置画面**：查看页（6080）映射到本机后，画面由内置 VNC（RFB）客户端直接画在窗口里（RFB 3.3 / 3.7 / 3.8，ZRLE / CopyRect / Raw，服务器分辨率变化自动跟随）。鼠标点击 / 拖动 / 滚轮、键盘直接操作（点一下画面获得键盘焦点）；工具条有后退 / 前进 / 刷新、地址栏、「输入文字」（经 CDP 插入，支持中文）、复制页面上选中的文字；服务器设了 VNC 密码时先输入密码（只用于本次连接，不保存）；画面断开可一键重连。系统浏览器保留为备用按钮。
- **查看凭据前真实验证身份**：Windows 上优先用 Windows Hello（指纹 / 人脸 / PIN，经 PowerShell 调系统验证）；没有 Windows Hello 或在 Linux 上，用「桌面版保护密码」（至少 4 位，只存本机：PBKDF2-SHA256 加盐哈希，放在加密文件里）。连续输错 5 次锁定 30 秒；「忘记密码」可重置，同时删除这台电脑上保存的凭据本机副本（服务器扩展包里的凭据不受影响）。取代 0.1.0 / 0.2.0 的确认框。
- **扩展包多设备**（需要扩展包 Companion 1.0.11）：手机已经认领扩展包后，桌面版也能同时使用。在已配对设备上生成一次性设备码（桌面版凭据页「扩展包设备」卡片里有按钮），或在服务器上运行 `sudo dsh-companion add-device`（非 root / 插件形态不加 sudo），10 分钟内在桌面版「需要配对」页输入即可；设备码只存哈希、用一次即作废，连续输错 10 次锁定 10 分钟。「扩展包设备」卡片可查看设备列表、移除设备。安卓版界面不显示这些入口，行为不变。
- 测试：新增保护密码、Windows Hello 输出解析、终端 WebSocket 通道、VNC 解码（Raw + ZRLE 各子编码、跨消息 zlib 流、鼠标消息）单元测试。

**桌面版下一版计划**

- 扩展页与浏览器页改为窗口内嵌 JCEF（Chromium），不再依赖系统浏览器。
- 逐页对照安卓复核：消息通道、换机同步、产物文件、用量统计、MCP、快照等页面的交互与文案。

## DSH 桌面版 0.4.0（desktop-v0.4.0，Windows / Linux）· 内嵌浏览器（扩展页 / 浏览器页在窗口内显示）

发布页：https://github.com/qdmz/dsh-android-app/releases/tag/desktop-v0.4.0 （非 Latest；安卓 Latest 不受影响）。

- **内嵌浏览器（JCEF / Chromium 146）**：扩展页与「浏览器（端口映射）」页默认直接在本程序窗口里显示，不再跳系统浏览器。工具条有后退 / 前进 / 刷新或停止、地址栏、缩放、页内查找、开发者工具、「在系统浏览器打开」（备用）。扩展页为受限页：只能停在本扩展的本机地址内，跳到外部的链接与新窗口交给系统浏览器；扩展页 bridge 新增 `close`（内嵌时关闭页面）与 `embedded` 标记（页面可据此隐藏自己的关闭按钮）。
- **Chromium 组件按需下载**：安装包只多了 JCEF 的 Java 部分（约 2.5 MB）；第一次打开内嵌页时显示「内嵌浏览器」卡片，点「下载并启用」才下载本平台组件（Windows x64 约 162 MB、Linux x64 约 148 MB），依次尝试阿里云 / 华为云 / 腾讯云 Maven 镜像 → Maven Central → GitHub，支持断点续传，大小与 SHA-256 固定在程序里，不一致一律丢弃。解包后与浏览数据合计**占用磁盘约 460 MB**（在数据目录 `jcef/`、`jcef-profile/` 下）。不想下载可以继续用系统浏览器，也可以在卡片里勾选「扩展页与浏览器页总是用系统浏览器打开」；不支持的平台（Windows ARM、32 位系统）自动退回系统浏览器。
- **公网线路即时切换**：内嵌浏览器经本机路由代理（只绑 127.0.0.1）上网，浏览器页的「公网经 DSH 宿主」开关即时生效、不用重启：打开时公网请求经加密通道转给宿主 HTTP 代理（同安卓「经 DSH 宿主」），关闭时本机直连并沿用系统代理（Windows Internet 设置 / Linux `https_proxy` 等）。映射到本机的端口与扩展页不经代理，不受影响；系统浏览器也不受影响。
- 打包后自检加「jcef」一步（只检查 Java 侧：JCEF 版本与固定校验值一致、本平台有组件可下、路由代理能启动；不联网下载）。新增 DeskV040Test 7 项（路由代理直连改写 / CONNECT 隧道 / 上游代理原样转发 / 不可达回 502 / 跟随系统代理、组件校验值与镜像地址、扩展页源限制）。

**已知问题**

- 内嵌网页区是原生（Swing）组件，Compose 画在它上层的弹出菜单、下拉框、对话框可能被网页区盖住；遇到时先把网页滚开，或改用系统浏览器打开。
- Chromium 组件约 150–165 MB 下载、解包后约 460 MB 磁盘，首次使用需要一次联网；离线电脑可设置环境变量 `DSH_JCEF_JAR` 指向事先下载好的组件 jar（仍做 SHA-256 校验）。

**桌面版下一版计划**

- 消息通道、QQ 机器人、MCP 等协议层功能逐项做端到端复核（连真实宿主对照安卓版的请求与结果）。
- 逐页对照安卓复核换机同步、产物文件、用量统计、快照等页面的交互与文案。

## DSH 桌面版 0.5.0（desktop-v0.5.0，Windows / Linux）· 逐功能对照安卓、弹窗不再被网页区盖住、协议层端到端复核

发布页：https://github.com/qdmz/dsh-android-app/releases/tag/desktop-v0.5.0 （非 Latest；安卓 Latest 不受影响）。


- **功能对照表**：新增 [desktop/PARITY.md](desktop/PARITY.md)，逐项列出每个功能在桌面版上是「已对齐 / 平台替代 / 缺失 / 未验证」。平台替代：小组件 → 托盘提示，系统选字菜单 → 剪贴板助手 + 拖放，指纹 / 锁屏 → Windows Hello / 桌面保护密码，前台保活服务 → 托盘，摄像头扫码 → 截屏 / 图片文件识别。
- **弹窗不再被盖住**：弹出菜单、下拉框、对话框改用独立的顶层窗口绘制（`compose.layers.type=WINDOW`），内嵌浏览器（JCEF）和终端页面上也能正常显示在最上层。个别桌面环境如有异常，可设环境变量 `DSH_LAYERS=COMPONENT` 回到旧行为。
- **桌面措辞**：共享界面里指客户端本机的「手机 / phone」统一读作「本机 / 设备」（确实指安卓手机的说法如「从旧手机导入」「手机号」保留）；App 设置不再显示「跟随壁纸取色」「屏幕方向」，「后台保持连接」说明改为托盘，设备密钥说明改为本机 AES-256-GCM 加密文件，布局项称「单栏 / 双栏」。
- **浏览器页**：书签（工具条星标）、历史、起始页「最近访问」，可清空历史；复制当前链接、复制诊断。
- **终端**：可调字号（8–32，点数字复位 14），改动对已打开的标签就地生效并记住。
- **托盘**：提示文字显示运行中 / 待处理（待审批、待回答）数；托盘菜单列出最近 4 个会话（待处理 / 运行中优先），点开直接进入对话——对应安卓桌面小组件。
- **快照页修复**：部分宿主（移动插件 0.5.238 + DSH 0.2.3）没有 `/snapshots/*` 路由时由网页层返回无错误码的 401，桌面版现在把它当作旧宿主、回退到开发工具扩展接口，不再报「未授权」。安卓版行为未改。
- **协议层端到端复核**：沙箱连 LAN 测试宿主（DSH 0.2.3 + 移动插件 0.5.238 + 消息通道插件 0.2.3），用桌面版编译产物逐项调用 62 个接口（配对、会话 / 对话、文件、Git、快照、消息通道、QQ 机器人、MCP、技能、定时任务、换机同步、用量、产物、凭据、扩展等），全部通过。
- 打包后自检新增「layers」「flavor-text」两步；新增 DeskV050Test（文案改写、弹窗图层默认值）。

**仍缺（见 desktop/PARITY.md）**

- 本机语音识别（桌面只走宿主识别）、Windows DPAPI、macOS 版、Windows 代码签名；Windows ARM / 32 位不支持内嵌浏览器。

**未验证**

- 真实 Windows / Linux（含 Wayland）桌面上的独立窗口弹窗、托盘菜单、通知、拖放、截屏识别；真实 IM 账号下的消息通道 / QQ 机器人；中转线路。

## DSH 桌面版 0.5.1（desktop-v0.5.1，Windows / Linux）· 本机语音识别回退、聊天图片压缩、Windows DPAPI

发布页：https://github.com/qdmz/dsh-android-app/releases/tag/desktop-v0.5.1 （非 Latest；安卓 Latest 不受影响）。

- **本机语音识别（离线回退）**：宿主（DSH）没有语音识别服务时，点麦克风会提示下载免费的离线识别组件 Vosk（Apache-2.0），之后在这台电脑上识别，录音不上传，边说边显示半句；宿主识别失败时，若本机已装组件，用同一段录音在本机再识别一次。首次下载引擎约 25 MB（来自 Maven 上的 `com.alphacephei:vosk:0.3.45`，阿里云 / 华为云 / 腾讯云镜像优先，再 Maven Central）和所选语言模型约 40 MB（中文 `vosk-model-small-cn-0.22` 或英文 `vosk-model-small-en-us-0.15`，hf-mirror 优先，再 alphacephei.com / Hugging Face）；大小与 SHA-256 固定在程序里，支持断点续传，不一致一律丢弃。组件放在数据目录 `vosk/` 下，可在同一对话框里一键删除。只支持 Windows x64 与 Linux x64；其它系统 / 架构（Windows ARM、Linux arm64 等）会明确提示改用宿主识别。安装包不变大（引擎不随安装包分发）。
- **聊天图片发送前压缩**：与安卓同一套上限——PNG / JPEG / WebP / GIF 且不超过 1.5 MB 原样发送；否则按 2 的幂次下采样到长边 ≤ 3072 再缩到长边 ≤ 2048，JPEG 质量 85，仍超过 1.5 MB 走分片上传。桌面另外：按 EXIF 方向把照片转正（带旋转标记的 JPEG 即使很小也会重编码），有透明像素的 PNG 先保持 PNG（透明不丢），超过 1.5 MB 才铺白底转 JPEG，重编码的图不带 EXIF（去掉 GPS 等元数据）；可读 WebP（TwelveMonkeys）。「图片」按钮选文件、拖放、**粘贴**（新增：聊天页里剪贴板是截图 / 图片 / 文件时 Ctrl+V 直接成为附件）都走这一套。
- **Windows DPAPI**：Windows 上本机主密钥（加密保存凭据、配对身份、桌面保护密码等的 AES-256 密钥）改由 DPAPI（当前用户范围，附加本程序专用熵）保护，保存为 `secure.key.dpapi`，换一个 Windows 用户或把文件拷到别的电脑都解不开。旧版的 `secure.key` 首次启动时自动迁移：写好并读回核对一致后才抹掉旧文件，任何一步失败都继续用旧方式、下次再试。需要降级回 0.5.0 时，先设环境变量 `DSH_DPAPI=off` 启动一次 0.5.1，密钥会还原为 `secure.key`。Linux 保持原方案（`~/.config/dsh-desktop/secure.key`，0600）。
- [desktop/PARITY.md](desktop/PARITY.md) 把这三项改为已对齐 / 平台替代。
- 打包后自检新增「key-store」（Windows 上确认 DPAPI 生效且无明文密钥，并做一次迁移 + 回退）、「image-compress」、「vosk」三步；新增 DeskV051Test（DPAPI 真实加解密与迁移只在 Windows runner 上跑；迁移 / 失败保留 / 回退逻辑两平台都跑；EXIF 旋转、长边上限、透明 PNG、WebP）和 DeskVoskE2eTest（CI 两个 runner 上真实下载引擎与英文模型并识别一段英文录音，下载失败时跳过）。安卓版行为与版本号不变。

**未验证**

- 真实 Windows / Linux 桌面上的麦克风录音与本机识别效果（沙箱只用 Linux arm64 的 libvosk 与示例录音测过流程；CI runner 上没有麦克风）、组件在国内网络下的实际下载速度；真实 Windows 用户目录含中文时模型路径（程序会改用 8.3 短路径）。
- 粘贴截图 / 拖放图片在真实桌面上的表现；DPAPI 在真实 Windows 电脑（含漫游配置文件、域账户）上的迁移。
