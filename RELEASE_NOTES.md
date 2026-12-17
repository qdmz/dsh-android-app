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
