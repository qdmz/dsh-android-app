# DSH Mobile Companion（DSH 移动端服务器扩展包）

[English](README.en.md)

DSH 移动端的核心功能只需要 **DSH + WNLUO 移动端插件**。这个扩展包是可选的，装在 DSH 所在的 Linux 服务器上，给 App 增加需要服务器侧组件的功能。全部端口只绑 `127.0.0.1`，手机经移动端插件的**端到端加密预览管道**访问，DSH agent 经本机 MCP 地址访问，不对外开放任何端口。

| 模块 | 作用 | 需要 root | 纯 Node |
|---|---|---|---|
| `--credentials` | 凭据库 + `dsh-credentials` MCP（`list_sites` / `fill_login`：agent 在服务器浏览器里自动登录，看不到密码） | 否 | 是 |
| `--connectors` | 连接器 MCP：GitHub、Gmail、Google Drive、阿里云盘 | 否 | 是 |
| `--terminal` | 终端：PTY over WebSocket（127.0.0.1:8933），App 里的「终端」页 | 否（root 安装时可指定登录用户） | 是（+ python3 标准库） |
| `--agents` | Agent 管理 + 多 Agent 协作群（1.0.8+）：扫描 Claude Code / Codex CLI / Gemini CLI / Qwen Code / OpenCode / Pi / DSH，自定义 CLI / OpenAI 兼容 Agent，分工做 / 各想各的、成员权限 auto / ask / readonly、审批、取消 | 否（root 安装时以 `--agent-user` 运行） | 是 |
| `--browser` | 服务器浏览器（Xvfb + Chromium + noVNC + Playwright MCP），= `host-tools/server-browser` | **是** | 否（装系统包） |
| `--channels` | 消息通道（规划中，本版未发布） | — | — |

## 安装

```bash
# 已装过：升级并加上 Agent / 协作群（重新运行会保留已装模块、凭据库、配对）
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash -s -- --agents
# 全新安装默认：凭据 + 连接器 + Agent / 协作群
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash
# 选模块
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash -s -- --credentials --connectors --terminal
# 全部（含服务器浏览器）
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash -s -- --all
# 没有 root：只装纯 Node 模块，以当前用户运行（systemd --user；没有时用后台进程）
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | bash -s -- --credentials --connectors --terminal
```

jsDelivr 不通时把地址换成 `https://raw.githubusercontent.com/qdmz/dsh-android-app/main/host-tools/companion/install.sh`。

- 升级：重新运行安装命令（凭据库、配置、配对保留；1.0.8 起**已装的模块也保留**）。
- 追加模块：重新运行，只写要追加的模块即可（如 `--agents`）。
- 原来的服务器浏览器命令 `…/host-tools/server-browser/install.sh | sudo bash` 照常可用；`--browser` 就是调用它，它的选项用 `--browser-opt` 传，如 `--browser-opt --with-proxy`、`--browser-opt "--preset tablet"`（`--with-proxy` 也可直接写）。
- 其他选项：`--terminal-user NAME`（终端以哪个用户登录，默认 sudo 前的用户）、`--register-dsh`、`--port 8932`、`--terminal-port 8933`、`--mirror cn|global`、`--uninstall [--purge]`。
- 需要 Node.js ≥ 22：系统里有就用（root 安装时不用家目录里的 nvm 版本），没有就自动下载到 `/opt/dsh-companion/node`（国内自动用 npmmirror）。

root 安装布局：程序 `/opt/dsh-companion`，配置 `/etc/dsh-companion/config.env`，凭据库 `/var/lib/dsh-companion`（属主 `dsh-companion`，0700），服务 `dsh-companion.service`（以系统用户 `dsh-companion` 运行）与 `dsh-companion-terminal.service`（以 `--terminal-user` 运行），1.0.9 起每个服务配一个同名 `.socket`（socket 激活）与看门狗 `dsh-companion-watchdog.timer`。

管理命令：

```bash
dsh-companion status                  # 各模块是否在线
dsh-companion up | doctor             # 拉起已装模块 / 体检（1.0.9+，见「自动拉起」）
sudo dsh-companion restart | logs -f
sudo dsh-companion reset-pairing      # 换手机后清除配对
sudo dsh-companion register-dsh [credentials github gmail gdrive aliyundrive] [--patch …/cordis.patch.yml]
sudo dsh-companion uninstall [--purge]
```

## 自动拉起（1.0.9+）

App 打开「Agent 管理 / 协作群 / 凭据 / 连接器 / 终端 / 服务器浏览器」时连的是 127.0.0.1 上的这些服务。1.0.9 起扩展包保证它们「装了就能连上」：

| 安装方式 | 开机自启 | 被停 / 崩溃 / 没起来 | 挂死（连上不回话） |
|---|---|---|---|
| root（`sudo bash`） | systemd 单元 `enable` | **socket 激活**：`dsh-companion.socket`、`dsh-companion-terminal.socket`、`dsh-companion-agents.socket`、`dsh-browser-web.socket` 由 systemd 先在 127.0.0.1:8932 / 8933 / 8934 / 6080 上监听，App 第一条连接进来就把服务拉起（Node 接管 fd 3）；另有 `Restart=always` | 看门狗定时器 `dsh-companion-watchdog.timer` 每 2 分钟查一次 `/healthz`，无响应就重启 |
| 非 root + systemd --user | 开了 linger 才能开机自启、退出登录后继续运行（安装器会尝试 `loginctl enable-linger`，不行会提示 `sudo loginctl enable-linger 用户名`） | 同上（用户级 socket 激活 + `Restart=always`） | 用户级看门狗定时器；没开 linger 时另写 cron 兜底（`@reboot` 拉起 + 每 3 分钟看门狗，systemd --user 不在时以后台进程拉起） |
| 非 root、没有 systemd | cron `@reboot dsh-companion up` | cron 每 3 分钟 `dsh-companion watchdog` | 同左 |
| 插件形态 | 随 DSH 启动 | App 调唤醒接口时重新起内置 hub | — |

App 侧（1.1.8+）：进入这些页面时先探测，没回应就显示「正在唤醒服务…」，调唤醒接口（有的话）并退避重试约 13 秒，仍不行才显示说明页（带「尝试拉起」按钮和下面的命令）。

**唤醒接口（可选）**：把本目录的插件形态装进 DSH（与移动端插件同一个 profile）后，它在宿主网页端口上登记 `/api/dsh-companion/v1/wake`（只有已登录 / 已配对的手机经移动端插件的 extension/data 通道能调）。服务器上装了一键安装包时，插件**不另起第二套服务**，只当唤醒器：以 DSH 的用户身份运行固定命令 `<安装目录>/bin/dsh-companion up`，不接受任何参数、不能执行别的命令。root 安装靠 socket 激活已经够用，唤醒器主要帮非 root / 无 systemd 的安装。

```bash
dsh-companion up        # 拉起所有已装模块并等到健康（不需要 root：系统服务连一下端口就由 socket 激活拉起）
dsh-companion doctor    # 逐项体检：Node、单元 / socket、端口、看门狗、linger、cron、最近日志，并给出修法
dsh-companion status    # 各模块是否在线 + 自动拉起方式
sudo dsh-companion stop # 明确停掉（socket 与看门狗也不再拉起；start / up 恢复）
```

**从 1.0.8 及以前升级**：重新运行一次安装命令即可（保留已装模块、端口、凭据库、手机配对与令牌），旧的常驻服务会换成 socket 激活 + 看门狗：

```bash
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash
# 装了服务器浏览器的，带上 --browser 让它也升级到 socket 激活（会重跑浏览器安装器；其它已装模块照样保留）
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash -s -- --browser
```

## 插件形态（不需要 root）

纯 Node 的模块（凭据、连接器、终端）同时打包成一个 DSH 插件（组合包）：`host-tools/companion/plugin`。在 DSH 网页版「插件」页按 spec 安装：

```
github:qdmz/dsh-android-app#path:/host-tools/companion/plugin
```

或本地路径（先 `git clone`）：`/path/to/dsh-android-app/host-tools/companion/plugin`。插件随 DSH 启动，在宿主进程里起同样的 127.0.0.1:8932 / 8933 服务，并自动把 `credentials` MCP 注册进 DSH；数据在 `~/.dsh/companion`。如果服务器上装了一键安装包（有 `/etc/dsh-companion` 或 `~/.config/dsh-companion` 配置），插件不另起服务，只提供唤醒接口（见「自动拉起」）。命令行安装：`dsh plugin --profile web add github:qdmz/dsh-android-app#path:/host-tools/companion/plugin`（profile 换成移动端插件所在的那个），然后重启 DSH。

区别：插件形态下一切以 DSH 的系统用户运行，**凭据库密钥与 agent 同一用户**（agent 有 shell 时理论上能读到密钥文件），隔离弱于一键包（一键包里凭据库属于专用系统用户 `dsh-companion`）。服务器浏览器需要 root 装系统包，只能用一键包。本插件没有提交到 WNLUO 的插件市场索引，需要按 spec / 路径安装。沙箱里在 DSH 0.2.3-alpha 上以 `--patch` 方式加载验证过（插件起服务、MCP 用官方 SDK 客户端连通）；经网页版「插件」页安装的流程未实测。

## 配对与安全

- 第一次在 App 打开「凭据 / 连接器 / 终端」页时，App 认领扩展包，拿到管理令牌（存手机 Android Keystore 加密存储）。之后只认这台手机；换手机先 `sudo dsh-companion reset-pairing`。
- 凭据库：AES-256-GCM 加密的单文件，密钥是同目录 32 字节随机文件（0600）。HTTP 接口与 MCP 只返回站点、用户名、模式，**没有任何读取密码的接口**；`fill_login` 经 CDP 把密码直接输进服务器浏览器的输入框，并且只在页面域名属于该站点时才填（防钓鱼）。
- 「只存手机」的凭据：服务器上只有站点和用户名。agent 调 `fill_login` 时扩展包挂起请求，App 前台时弹窗（显示站点、账号、用途），你验证指纹/锁屏后，密码（和现算的 6 位 TOTP 码，不发密钥）经加密管道一次性下发，用完即丢，不落盘。请求最长等 2 分钟。
- 审计：`/var/lib/dsh-companion/audit.jsonl` 记录时间、站点、用途、结果、连接器授权与配对，不含秘密；App「凭据 → 审计」可看。
- 已知局限：agent 拿着 Playwright MCP 时可以读取页面 DOM，理论上能在填入后读出输入框里的值；不需要时别让 agent 同时用 `browser` 工具读密码框。

## 连接器接入步骤

App「连接器」页：每个连接器显示 已连接 / 未连接 / 错误，可连接、测试、断开、**加到 DSH**（写宿主 mcp-manager 的 `servers.<名称>`，即时生效）。agent 工具名 `mcp__github__*`、`mcp__gmail__*`、`mcp__gdrive__*`、`mcp__aliyundrive__*`。

### GitHub（token）

1. GitHub → Settings → Developer settings → Personal access tokens → Fine-grained tokens → Generate（只选需要的仓库；权限：Contents、Issues、Pull requests 读或读写，Metadata 只读）。
2. App「连接器 → GitHub → 连接」粘贴 token。扩展包用 `GET /user` 校验后存进凭据库。
3. 工具：`get_me`、`search_repositories`、`get_repository`、`get_file_contents`、`list_issues`、`get_issue`、`search_issues`、`list_pull_requests`、`list_commits`（只读），`create_issue`、`add_issue_comment`（写）。这是与官方 GitHub MCP server 同类的精简实现（零依赖，token 不出凭据库）；需要完整工具集时可另装官方 `github/github-mcp-server`。

### Gmail 与 Google Drive（OAuth，自建客户端）

Google 不允许第三方共用客户端访问 Gmail，需要你自己建一个（免费）：

1. 打开 https://console.cloud.google.com/ → 新建项目。
2. 「API 和服务 → 库」：启用 **Gmail API** 和 **Google Drive API**。
3. 「OAuth 同意屏幕」：用户类型选「外部」，填应用名和邮箱；「测试用户」里加上你自己的 Gmail（应用保持「测试」状态即可自用；测试状态下 refresh token 7 天过期，需长期使用时把应用「发布」——敏感范围会提示未验证，自用可继续）。
4. 「凭据 → 创建凭据 → OAuth 客户端 ID」，应用类型选 **桌面应用**，得到 Client ID 与 Client secret。
5. App「连接器 → Gmail（或 Google Drive）→ 连接」填 Client ID / secret（两者共用），然后二选一：
   - **在服务器浏览器授权**（推荐）：授权页在服务器的 Chromium 打开，完成后跳回 `http://127.0.0.1:8932/oauth/google/callback`，自动换取 refresh token；
   - **在手机浏览器授权**：完成后浏览器跳到 `http://127.0.0.1:8932/…` 显示无法访问，把这一页的完整地址粘回 App。
6. 范围：Gmail 用 `gmail.modify`（读、草稿、发送、标签），Drive 用 `drive`。工具：`gmail_search`、`gmail_read`、`gmail_create_draft`、`gmail_send`、`gmail_list_labels`；`drive_search`、`drive_list`、`drive_read_text`、`drive_download`、`drive_upload`。下载默认存到服务器 `/tmp/dsh-companion-files/`。

说明：本版没有采用第三方 Gmail/Drive MCP（如 google_workspace_mcp）而是内置实现，原因是那些实现把 OAuth token 以明文 JSON 存在家目录，且需要额外的 Python/uv 环境；内置实现把 refresh token 留在加密凭据库里。

### 阿里云盘（开放平台）

1. 在阿里云盘开放平台 https://www.alipan.com/developer 申请应用（个人开发者可申请，需审核），得到 App ID（client_id）与 App Secret。权限勾选 `user:base`、`file:all:read`、`file:all:write`，要分享链接再加 `file:share:write`。回调地址随意（扫码授权用不到）。
2. App「连接器 → 阿里云盘 → 连接」填 App ID（只填 ID 时用 PKCE 扫码，也可同时填 Secret），点「生成授权二维码」，用阿里云盘 App 扫码确认（可在另一台设备打开二维码链接扫，或在手机上直接打开链接确认）。App 每 2.5 秒查询状态，成功后 refresh token 存入凭据库。
3. 也可以直接粘贴一个开放平台的 refresh token。
4. 工具：`aliyundrive_list`、`aliyundrive_search`、`aliyundrive_download`（存服务器或只要临时链接）、`aliyundrive_upload`（分片，64 MB/片）、`aliyundrive_share`。

沙箱只验证到「授权前一步」：开放平台二维码接口可达（用假 App ID 返回 `app not exists`）；扫码、文件操作与分享接口未实测（`openFile/createShare` 的路径按社区 SDK 实现，未与官方文档逐字核对）。

### 百度网盘（本版不做，可行性）

百度网盘开放平台（https://pan.baidu.com/union）支持个人开发者：OAuth 授权码 / 设备码（device code，适合服务器）流程，access token 30 天、refresh token 10 年；有文件列表、搜索、分片上传（precreate → superfile2 → create）、下载（dlink，需 `User-Agent: pan.baidu.com`）的官方接口；创建分享链接的接口不对普通应用开放。结论：可按阿里云盘同样的方式接入（设备码授权更顺），计划下一版做。

## Agent 管理与协作群（--agents，1.0.8+）

- **内置 Agent**：扫描 PATH（另含 `~/.local/bin`、`~/.npm-global/bin`、`~/.bun/bin`、`~/.opencode/bin`、nvm 各版本 bin 等）里的 `claude`、`codex`、`gemini`、`qwen`、`opencode`、`pi`、`dsh`，用 `--version` 取版本。DSH 成员用 `dsh headless` 运行（插件形态直接用宿主自己的 bin.js）。
- **自定义 Agent**：`type=cli` 命令模板（如 `mycli -p {prompt}`；`{prompt}` 作为一个参数，模板里没有 `{prompt}` 时提示词走 stdin；`{cwd}` = 工作目录；不经 shell），可写 / 只读时追加的参数、环境变量（勾「敏感」的值存加密库）、超时；`type=openai` 任何 OpenAI 兼容 Chat Completions 服务（baseUrl、model、apiKey 存加密库），只回答文字、权限固定只读。
- **协作群**：`split` 分工做——lead 把目标拆成 N 份（N = 成员数），各成员各做一份，最后 lead 汇总；`parallel` 各想各的——每个成员独立回答（互相看不到），lead 合成一个结论。lead 拆分 / 汇总都以只读参数运行。
- **权限**：`auto` 以可写参数运行（claude `--permission-mode acceptEdits`、codex `--full-auto`、gemini `--approval-mode auto_edit`、qwen `auto-edit`、opencode 默认 build、dsh `workspace-write`）；`readonly` 只读参数（claude `plan`、codex `--sandbox read-only`、gemini `default`、qwen `plan`、opencode `--agent plan`、pi `--tools read,grep,find,ls`、dsh `read-only`）；`ask` 先以只读参数跑出「打算怎么改」→ App 弹审批 → 允许后以可写参数执行该方案，拒绝 / 30 分钟无人处理则只保留方案。
- 每个 agent 子进程单独一个进程组，超时（默认 30 分钟）/ 取消时整组杀掉；输出上限 256 KB；群状态存 `<数据目录>/agents/groups/*.json`，只留最近 50 个已结束的群；服务重启时未完成的群标为失败。
- **运行用户**：非 root 安装 / 插件形态在 hub 进程里，以你的用户运行；root 安装时单独起 `dsh-companion-agents.service`（127.0.0.1:8934，`--agent-user`，默认 sudo 前的用户，直接 root 运行安装器则为 root），hub 用 `/etc/dsh-companion/agents.env` 里的共享密钥转发，数据在该用户的 `~/.local/state/dsh-companion/agents`。agent 命令要在该用户下已登录（如先 `claude` / `codex login`）。
- 接口定义见仓库根目录说明（App 与鸿蒙端共用）：`GET/POST /api/agents`、`POST /api/agents/scan`、`POST /api/agents/:id/test`、`POST/GET /api/groups`、`GET /api/groups/:id`、`GET /api/groups/:id/events?since=N`（轮询或 SSE）、`POST /api/groups/:id/approve`、`POST /api/groups/:id/cancel`；能力探测 `GET /api/status` 的 `features` 含 `agents`、`groups`。

## 终端

`--terminal` 在 127.0.0.1:8933 起 PTY 服务（Python 标准库 `pty` 助手，免编译 node-pty；页面用 xterm.js 5.5，随包内置）。App 经加密预览管道连接，票据由 8932 用 HMAC 签发（12 小时有效，只有配对的手机能拿到）。断线后服务器端会话保留 10 分钟，同一标签重连会回放最近输出。

## 端口

| 端口 | 服务 |
|---|---|
| 127.0.0.1:8932 | 管理 API（`/api/*`，需配对令牌）、MCP（`/mcp/credentials`、`/mcp/github`、`/mcp/gmail`、`/mcp/gdrive`、`/mcp/aliyundrive`）、Google OAuth 回调 |
| 127.0.0.1:8933 | 终端页面与 PTY WebSocket（需票据） |
| 127.0.0.1:8934 | Agent / 协作群服务（仅 root 安装；hub 带共享密钥转发 `/api/agents*`、`/api/groups*`） |
| 127.0.0.1:6080 / 9222 / 8931 | 服务器浏览器模块（查看页 / CDP / Playwright MCP） |

每个端口都有 `GET /healthz`（不需要令牌，只回 ok / 版本 / 是否经 socket 激活），供看门狗与 `dsh-companion up` 使用。

## 开发

改了 `hub/`、`files/`、`uninstall.sh` 或 `../server-browser/install.sh` 后运行 `bash host-tools/companion/build.sh`（同步 `plugin/hub` 并重建 install.sh 内嵌包）。CI 跑 `verify-payload.sh`、`test/smoke.mjs`、`node --test test/socket-activation.test.mjs test/plugin-wake.test.mjs`、`test/install-dryrun.sh`（systemctl 桩 + 真实 systemd-socket-activate，干跑安装 / 升级 / 无 systemd 三种情况）与 `node --test test/agents.test.mjs`（用 `test/fake-agents/fake-agent.cjs` 冒充各家 CLI，覆盖扫描、自定义 Agent、权限参数、split / parallel、ask 审批、超时、取消杀进程组、HTTP / SSE、root 布局的转发）。
