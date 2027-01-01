# DSH Mobile Companion 更新记录 / Changelog

## 1.0.11（2027-01-01）· 多设备 / Multiple devices

**中文**

- **多设备**：扩展包以前只认第一台认领的设备，手机配对后桌面版就只能清除配对。现在可以再加设备：在已配对的设备上生成一次性设备码（`POST /api/devices/invite`，DSH 桌面版 0.3.0「扩展包设备」里有按钮），或在服务器上运行 `sudo dsh-companion add-device`（非 root / 插件形态不加 sudo），10 分钟内在新设备上输入即可；码只存哈希、用一次即作废，连续输错 10 次限流 10 分钟。
- 设备列表与移除：`GET /api/devices`、`DELETE /api/devices/<id>`；`/api/status` 的 features 多了 `multi-device`。`reset-pairing` 仍然清除全部设备（并作废未用的设备码）。
- 首台设备的认领方式不变，安卓 App 无需更新。

**English**

- **Multiple devices**: the companion used to trust only the first device that claimed it, so once a phone was paired the desktop app had to reset the pairing. You can now add devices: generate a single-use device code on a paired device (`POST /api/devices/invite`; DSH Desktop 0.3.0 has a button under "Companion devices") or run `sudo dsh-companion add-device` on the server (no sudo for non-root / plugin installs), then enter it on the new device within 10 minutes. Codes are stored hashed and die after one use; 10 wrong attempts lock claiming for 10 minutes.
- Device list and removal: `GET /api/devices`, `DELETE /api/devices/<id>`; `/api/status` features now include `multi-device`. `reset-pairing` still clears every device (and voids unused codes).
- The first device claims exactly as before; the Android app needs no update.

## 1.0.10（2026-12-29）· Gitee 连接器 + GitHub Actions 工具 / Gitee connector + GitHub Actions tools

**中文**

- 补记版本号：App v1.1.15–v1.1.17 期间加进扩展包的改动此前没有抬版本（仍显示 1.0.9），无法分辨是否含 Gitee，本版统一记为 1.0.10。重新运行安装命令即可升级，保留模块、端口、凭据库与手机配对。
- **Gitee 连接器**：私人令牌存加密凭据库（连接时校验 `/user`），MCP 工具 `gitee_user`、`gitee_repos`、`gitee_pulls`、`gitee_pull_detail`、`gitee_issues` 等；令牌只拼进请求 URL，不进日志与回包。Gitee Go 流水线没有公开 OpenAPI，不提供工具。
- **GitHub Actions**：GitHub 连接器新增 `github_actions_runs`（列运行记录）与 `github_actions_dispatch`（触发 workflow，写操作）；独立扩展 dsh-mobile-devtools 0.3.3 的 `/git/actions*` 优先经这两个工具取数。
- App 连接器页：Companion 不含 Gitee 时显示「需更新 Companion」占位卡。

**English**

- Version catch-up: changes added to the companion during app v1.1.15–v1.1.17 never bumped its version (still 1.0.9), so there was no way to tell whether Gitee was included; they are now released as 1.0.10. Re-run the installer to upgrade; modules, ports, vault and phone pairing are kept.
- **Gitee connector**: personal access token kept in the encrypted vault (verified against `/user` on connect); MCP tools `gitee_user`, `gitee_repos`, `gitee_pulls`, `gitee_pull_detail`, `gitee_issues` and more. The token only goes into request URLs, never into logs or replies. Gitee Go pipelines have no public OpenAPI, so there is no tool for them.
- **GitHub Actions**: the GitHub connector gains `github_actions_runs` (list runs) and `github_actions_dispatch` (trigger a workflow, write action); the standalone dsh-mobile-devtools 0.3.3 `/git/actions*` routes use them first.
- App Connectors page: a "Update Companion" placeholder card appears when the companion lacks Gitee.

## 1.0.9（2026-12-22）· 自动拉起 / auto-start

**中文**

- **systemd socket 激活**：root 安装与 systemd --user 安装为 hub（8932）、终端（8933）、Agent 服务（8934，root）各写一个同名 `.socket`，由 systemd 先在 127.0.0.1 上监听；服务没启动、被停或崩溃时，App 的第一条连接就会把它拉起（Node 经 `LISTEN_FDS` 接管 fd 3，不是 socket 激活启动的照常自己 listen）。服务器浏览器（随包的 server-browser 1.0.7）查看页 6080 同样有 `dsh-browser-web.socket`，连带拉起显示 / VNC / Chromium。
- `Restart=always` + `StartLimitIntervalSec=0`（不会因连续崩溃被 systemd 放弃）+ `TimeoutStopSec=10`。
- **看门狗**：`dsh-companion-watchdog.timer` 每 2 分钟查各模块 `/healthz`，挂死（连上不回话）或没在跑就重启；`dsh-companion stop` 停掉的不会被拉起。
- **非 root**：systemd --user 时尝试 `loginctl enable-linger`；开不了（或根本没有 systemd）时写 cron 兜底：`@reboot dsh-companion up` + 每 3 分钟 `dsh-companion watchdog`；后台进程用 setsid 脱离调用者。
- **新命令**：`dsh-companion up`（拉起所有已装模块并等到健康；不需要 root）、`dsh-companion doctor`（逐项体检并给修法）；`status` 显示自动拉起方式。每个端口新增 `GET /healthz`。
- **插件形态 = 唤醒器**：DSH 插件登记 `/api/dsh-companion/v1/wake`（经移动端插件 extension/data，服务名 `dsh-mobile-companion`，需登录 / 配对）。插件形态重新起内置 hub；服务器上有一键安装包时插件不另起服务，只以 DSH 用户运行固定命令 `dsh-companion up`，不接受参数。
- **升级**：重新运行安装命令即可，保留模块、端口（以前重新运行会把自定义端口改回默认）、凭据库、手机配对；从无 systemd 模式升级会先停旧后台进程。socket 起不来时自动退回普通常驻服务并提示。
- 终端 PTY 子进程关闭继承来的 fd（不把监听套接字带进用户 shell）。

**English**

- **systemd socket activation** for the hub (8932), terminal (8933) and agents service (8934, root): systemd listens on 127.0.0.1 first, so a stopped / crashed / never-started service is started by the app's first connection (Node takes over fd 3 via `LISTEN_FDS`, and listens by itself otherwise). The bundled server browser 1.0.7 gets `dsh-browser-web.socket` for its 6080 viewer, which pulls in display / VNC / Chromium.
- `Restart=always` + `StartLimitIntervalSec=0` + `TimeoutStopSec=10`.
- **Watchdog**: `dsh-companion-watchdog.timer` checks each module's `/healthz` every 2 minutes and restarts hung or missing ones; modules stopped with `dsh-companion stop` stay stopped.
- **Non-root**: tries `loginctl enable-linger` for systemd --user; without linger (or without systemd) a cron fallback is installed (`@reboot dsh-companion up` + `dsh-companion watchdog` every 3 minutes); background processes are detached with setsid.
- **New commands**: `dsh-companion up` (start installed modules and wait until healthy; no root needed), `dsh-companion doctor`; `status` shows the auto-start mode. Every port now serves `GET /healthz`.
- **Plugin form doubles as a waker**: registers `/api/dsh-companion/v1/wake` (via the mobile plugin's extension/data, service `dsh-mobile-companion`, login / pairing required). In plugin form it restarts the in-process hub; with the one-line package installed it starts nothing itself and only runs the fixed `dsh-companion up` as DSH's user — no arguments.
- **Upgrade**: re-run the installer; modules, ports (custom ports used to be reset), vault and phone pairing are kept; old background processes are stopped when moving to systemd. If a socket can't be enabled the module falls back to an always-on service.
- The terminal's PTY child closes inherited fds (the listening socket never reaches the user's shell).

## 1.0.8（2026-12-18）

- Agent 管理 + 多 Agent 协作群（`--agents`）；重新运行安装器保留已装模块；修复 systemd EnvironmentFile 覆盖 Environment= 导致终端服务模块错。
- Agents + multi-agent groups (`--agents`); re-running the installer keeps installed modules; fixed the terminal unit picking the wrong modules.

## 1.0.7（2026-12-16）

- 首个版本：凭据库 + MCP、连接器（GitHub / Gmail / Google Drive / 阿里云盘）、终端、`--browser`。
- First release: vault + MCP, connectors, terminal, `--browser`.
