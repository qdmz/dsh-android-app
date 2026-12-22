# DSH Mobile Companion (server package for DSH Mobile)

[中文](README.md)

The app's core features only need **DSH + the WNLUO mobile plugin**. This optional package goes on the Linux server that runs DSH and adds features that need server-side components. Every port binds to `127.0.0.1`; the phone reaches it through the mobile plugin's **end-to-end encrypted preview channel**, the DSH agent through local MCP URLs. Nothing is exposed to the network.

| Module | What it does | Needs root | Pure Node |
|---|---|---|---|
| `--credentials` | Credential vault + `dsh-credentials` MCP (`list_sites` / `fill_login`: the agent signs in inside the server browser without seeing passwords) | no | yes |
| `--connectors` | Connector MCPs: GitHub, Gmail, Google Drive, Aliyun Drive | no | yes |
| `--terminal` | Terminal: PTY over WebSocket (127.0.0.1:8933), the app's Terminal page | no (root installs can pick the login user) | yes (+ python3 stdlib) |
| `--agents` | Agents + multi-agent groups (1.0.8+): scan Claude Code / Codex CLI / Gemini CLI / Qwen Code / OpenCode / Pi / DSH, custom CLI / OpenAI-compatible agents, split / each-answers groups, per-member auto / ask / readonly, approvals, cancel | no (root installs run it as `--agent-user`) | yes |
| `--browser` | Server browser (Xvfb + Chromium + noVNC + Playwright MCP) = `host-tools/server-browser` | **yes** | no (system packages) |
| `--channels` | Messaging channels (planned, not in this release) | — | — |

## Install

```bash
# already installed: upgrade and add agents/groups (keeps installed modules, vault, pairing)
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash -s -- --agents
# fresh-install default: credentials + connectors + agents
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash
# pick modules
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash -s -- --credentials --connectors --terminal
# everything (incl. server browser)
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash -s -- --all
# no root: pure-Node modules only, runs as your user (systemd --user, or a background process)
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | bash -s -- --credentials --connectors --terminal
```

If jsDelivr is blocked use `https://raw.githubusercontent.com/qdmz/dsh-android-app/main/host-tools/companion/install.sh`.

- Upgrade: run the installer again (vault, config, pairing **and previously installed modules** are kept since 1.0.8). Add modules: re-run with just the new ones (e.g. `--agents`).
- The old server-browser command `…/host-tools/server-browser/install.sh | sudo bash` still works; `--browser` simply runs it. Pass its options with `--browser-opt`, e.g. `--browser-opt --with-proxy`, `--browser-opt "--preset tablet"` (`--with-proxy` also works directly).
- Other options: `--terminal-user NAME` (defaults to the user who ran sudo), `--register-dsh`, `--port 8932`, `--terminal-port 8933`, `--mirror cn|global`, `--uninstall [--purge]`.
- Needs Node.js ≥ 22; uses the system one (not an nvm copy under /home for root installs) or downloads it into `/opt/dsh-companion/node`.

Root layout: program `/opt/dsh-companion`, config `/etc/dsh-companion/config.env`, vault `/var/lib/dsh-companion` (owned by system user `dsh-companion`, 0700), services `dsh-companion.service` and `dsh-companion-terminal.service`.

```bash
dsh-companion status
dsh-companion up | doctor             # start installed modules / health check (1.0.9+, see Auto-start)
sudo dsh-companion restart | logs -f
sudo dsh-companion reset-pairing      # after switching phones
sudo dsh-companion register-dsh [credentials github gmail gdrive aliyundrive] [--patch …/cordis.patch.yml]
sudo dsh-companion uninstall [--purge]
```

## Auto-start (1.0.9+)

The app's Agents / Groups / Credentials / Connectors / Terminal / Server browser pages talk to these 127.0.0.1 services. Since 1.0.9 the package makes sure that "installed" means "reachable":

| Install | Starts at boot | Stopped / crashed / never started | Hung (accepts but never answers) |
|---|---|---|---|
| root (`sudo bash`) | units enabled | **socket activation**: `dsh-companion.socket`, `dsh-companion-terminal.socket`, `dsh-companion-agents.socket`, `dsh-browser-web.socket` listen on 127.0.0.1:8932 / 8933 / 8934 / 6080; the app's first connection starts the service (Node takes over fd 3); plus `Restart=always` | `dsh-companion-watchdog.timer` checks `/healthz` every 2 minutes and restarts what doesn't answer |
| non-root + systemd --user | only with linger (the installer tries `loginctl enable-linger`, otherwise asks for `sudo loginctl enable-linger USER`) | same (user-level socket activation + `Restart=always`) | user watchdog timer; without linger a cron fallback is added (`@reboot` start + watchdog every 3 minutes, starting background processes when systemd --user isn't there) |
| non-root, no systemd | cron `@reboot dsh-companion up` | cron `dsh-companion watchdog` every 3 minutes | same |
| plugin form | starts with DSH | the wake endpoint restarts the in-process hub | — |

App side (1.1.8+): on these pages the app probes first; if nothing answers it shows "Waking the service…", calls the wake endpoint (when present) and retries with back-off for about 13 seconds, and only then shows the help page (with a "Try to start it" button and the commands below).

**Wake endpoint (optional)**: install this directory's plugin form into DSH (the same profile as the mobile plugin). It registers `/api/dsh-companion/v1/wake` on the host's web port (callable only by a logged-in / paired phone through the mobile plugin's extension/data channel). When the one-line package is installed the plugin does **not** start a second copy; it only wakes: it runs the fixed command `<prefix>/bin/dsh-companion up` as DSH's user — no arguments, no other commands. Root installs are covered by socket activation already; the waker mainly helps non-root / no-systemd installs.

```bash
dsh-companion up        # start every installed module and wait until healthy (no root needed: system units start via socket activation)
dsh-companion doctor    # checks Node, units / sockets, ports, watchdog, linger, cron, recent logs, and suggests fixes
dsh-companion status
sudo dsh-companion stop # stop on purpose (sockets and the watchdog won't restart it; start / up undo this)
```

**Upgrading from 1.0.8 or earlier**: just run the installer again (modules, ports, vault, phone pairing and token are kept); the old always-on services become socket activation + watchdog:

```bash
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash
# with the server browser installed, add --browser so it gets socket activation too (re-runs the browser installer; other modules are kept)
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash -s -- --browser
```

## Plugin form (no root)

The pure-Node modules are also packaged as a DSH plugin (bundle) in `host-tools/companion/plugin`. Install it from DSH web's Plugins page by spec `github:qdmz/dsh-android-app#path:/host-tools/companion/plugin`, or by local path after a `git clone`. It starts the same 127.0.0.1:8932 / 8933 services inside the DSH process, registers the `credentials` MCP automatically, and keeps data in `~/.dsh/companion`. If the one-line package is installed (config in `/etc/dsh-companion` or `~/.config/dsh-companion`) the plugin starts nothing and only provides the wake endpoint (see Auto-start). CLI install: `dsh plugin --profile web add github:qdmz/dsh-android-app#path:/host-tools/companion/plugin` (use the profile the mobile plugin is in), then restart DSH.

Difference: everything runs as DSH's OS user, so **the vault key belongs to the same user as the agent** (an agent with a shell could read the key file) — weaker isolation than the one-line package, where the vault belongs to the dedicated `dsh-companion` user. The server browser needs root and is only in the one-line package. The plugin is not listed in WNLUO's market index; install by spec or path. Verified in the sandbox by loading it with `--patch` into DSH 0.2.3-alpha (services up, MCP reachable with the official SDK client); installing through the web Plugins page wasn't tested.

## Pairing & security

- The first time you open Credentials / Connectors / Terminal, the app claims the package and gets an admin token (kept in Android Keystore-backed storage). Only that phone is accepted afterwards; run `sudo dsh-companion reset-pairing` before switching phones.
- Vault: one AES-256-GCM file, key = a 32-byte random file (0600) next to it. The HTTP API and MCP return site, username and mode only — **there is no endpoint that returns a password**. `fill_login` types the password into the server browser over CDP and only on a page whose domain belongs to the site (anti-phishing).
- Phone-only credentials: the server only knows site and username. When the agent calls `fill_login` the request waits; the app (in the foreground) shows site, account and purpose; after your biometric / screen-lock check the password (plus a freshly computed 6-digit TOTP code, never the secret) is sent once over the encrypted channel, used, and dropped — never written to disk. Requests wait up to 2 minutes.
- Audit log (`audit.jsonl`): time, site, purpose, result, connector authorizations, pairing — no secrets. Viewable in the app under Credentials → Audit.
- Known limit: an agent that also drives the Playwright MCP can read the page DOM and could, in theory, read a filled password box.

## Connectors

The Connectors page shows each connector as connected / not connected / error, with Connect, Test, Disconnect and **Add to DSH** (writes `servers.<name>` in the host's mcp-manager, live). Agent tools: `mcp__github__*`, `mcp__gmail__*`, `mcp__gdrive__*`, `mcp__aliyundrive__*`.

**GitHub (token)** — create a fine-grained PAT (only the repos you need; Contents / Issues / Pull requests read or read-write), paste it in the app. Tools: `get_me`, `search_repositories`, `get_repository`, `get_file_contents`, `list_issues`, `get_issue`, `search_issues`, `list_pull_requests`, `list_commits` (read), `create_issue`, `add_issue_comment` (write). A compact equivalent of the official GitHub MCP server (zero deps, the token never leaves the vault); install `github/github-mcp-server` separately if you need its full tool set.

**Gmail & Google Drive (OAuth, your own client)**
1. https://console.cloud.google.com/ → new project → enable **Gmail API** and **Google Drive API**.
2. OAuth consent screen: External; add your own Gmail as a test user (testing-mode refresh tokens expire after 7 days; publish the app for long-term personal use — the unverified-app warning can be skipped for yourself).
3. Credentials → Create OAuth client ID → **Desktop app** → Client ID + secret.
4. In the app: Connectors → Gmail (or Drive) → Connect → enter the client (shared by both), then either **authorize in the server browser** (recommended: the consent page opens in the server's Chromium and lands on `http://127.0.0.1:8932/oauth/google/callback` automatically) or **authorize in the phone browser** and paste the final `http://127.0.0.1:8932/…` address back.
5. Scopes: `gmail.modify`, `drive`. Tools: `gmail_search`, `gmail_read`, `gmail_create_draft`, `gmail_send`, `gmail_list_labels`; `drive_search`, `drive_list`, `drive_read_text`, `drive_download`, `drive_upload`.

Why built-in rather than a third-party Gmail/Drive MCP (e.g. google_workspace_mcp): those store OAuth tokens as plaintext JSON in the home directory and need a Python/uv runtime; here the refresh token stays in the encrypted vault.

**Aliyun Drive (Open Platform)** — apply for an app at https://www.alipan.com/developer (individuals allowed, reviewed); scopes `user:base`, `file:all:read`, `file:all:write` (+ `file:share:write` for sharing). Enter the App ID (PKCE QR login; the secret is optional), tap "Generate QR code", scan and confirm with the Aliyun Drive app; or paste an Open Platform refresh token. Tools: `aliyundrive_list`, `aliyundrive_search`, `aliyundrive_download`, `aliyundrive_upload` (64 MB parts), `aliyundrive_share`. Sandbox-verified only up to the step before authorization (QR endpoint reachable; a fake App ID returns `app not exists`); scanning, file operations and the share endpoint (`openFile/createShare`, path taken from community SDKs) are untested.

**Baidu Netdisk (not in this release)** — feasible: the Open Platform allows individual developers, OAuth code / device-code flow (good for servers), 30-day access / 10-year refresh tokens, official list / search / chunked upload (precreate → superfile2 → create) / download (dlink with `User-Agent: pan.baidu.com`) APIs; creating share links isn't open to regular apps. Planned next, same approach as Aliyun Drive.

## Agents & groups (--agents, 1.0.8+)

- **Built-in agents**: scans PATH (plus `~/.local/bin`, `~/.npm-global/bin`, `~/.bun/bin`, `~/.opencode/bin`, nvm bins, …) for `claude`, `codex`, `gemini`, `qwen`, `opencode`, `pi`, `dsh` and reads `--version`. The DSH member runs `dsh headless` (the plugin form uses the host's own bin.js).
- **Custom agents**: `type=cli` command template (e.g. `mycli -p {prompt}`; `{prompt}` becomes one argument, without it the prompt goes to stdin; `{cwd}` = working dir; no shell), extra args for write / read-only, env vars (secret values go to the encrypted vault), timeout; `type=openai` any OpenAI-compatible Chat Completions endpoint (baseUrl, model, apiKey in the vault) — text only, always read-only.
- **Groups**: `split` — the lead splits the goal into N parts (N = members), each does one, the lead sums up; `parallel` — every member answers independently (they can't see each other), the lead merges one conclusion. The lead always runs read-only.
- **Permissions**: `auto` uses write flags (claude `--permission-mode acceptEdits`, codex `--full-auto`, gemini `--approval-mode auto_edit`, qwen `auto-edit`, opencode default build agent, dsh `workspace-write`); `readonly` uses read-only flags (claude `plan`, codex `--sandbox read-only`, gemini `default`, qwen `plan`, opencode `--agent plan`, pi `--tools read,grep,find,ls`, dsh `read-only`); `ask` first runs read-only to produce a plan → approval in the app → on Allow the plan is carried out with write flags; Reject / 30 min without an answer keeps just the plan.
- Each agent runs in its own process group, killed as a whole on timeout (default 30 min) or cancel; output is capped at 256 KB; group state lives in `<data dir>/agents/groups/*.json` (last 50 finished groups); unfinished groups are marked failed after a restart.
- **Which user**: non-root installs and the plugin form run agents inside the hub as your user; a root install adds `dsh-companion-agents.service` (127.0.0.1:8934, `--agent-user`, default the user before sudo, root if you ran the installer as root). The hub forwards with a shared secret from `/etc/dsh-companion/agents.env`; data lives in that user's `~/.local/state/dsh-companion/agents`. Log the CLIs in as that user first (e.g. `claude`, `codex login`).
- API (shared by the Android and HarmonyOS apps): `GET/POST /api/agents`, `POST /api/agents/scan`, `POST /api/agents/:id/test`, `POST/GET /api/groups`, `GET /api/groups/:id`, `GET /api/groups/:id/events?since=N` (poll or SSE), `POST /api/groups/:id/approve`, `POST /api/groups/:id/cancel`; capability probe: `features` in `GET /api/status` includes `agents` and `groups`.

## Terminal

`--terminal` runs a PTY service on 127.0.0.1:8933 (Python stdlib `pty` helper, no node-pty build; xterm.js 5.5 bundled). The app connects through the encrypted preview channel with an HMAC ticket issued by 8932 (12 h, only for the paired phone). Server-side sessions survive disconnects for 10 minutes and replay recent output on reconnect.

## Ports

| Port | Service |
|---|---|
| 127.0.0.1:8932 | Admin API (`/api/*`, paired token), MCP (`/mcp/credentials`, `/mcp/github`, `/mcp/gmail`, `/mcp/gdrive`, `/mcp/aliyundrive`), Google OAuth callback |
| 127.0.0.1:8933 | Terminal page and PTY WebSocket (ticket) |
| 127.0.0.1:8934 | Agents / groups service (root installs only; the hub forwards `/api/agents*`, `/api/groups*` with a shared secret) |
| 127.0.0.1:6080 / 9222 / 8931 | Server browser module (viewer / CDP / Playwright MCP) |

## Development

After changing `hub/`, `files/`, `uninstall.sh` or `../server-browser/install.sh`, run `bash host-tools/companion/build.sh` (syncs `plugin/hub` and rebuilds the embedded payload). CI runs `verify-payload.sh`, `test/smoke.mjs` and `node --test test/agents.test.mjs` (fake CLIs in `test/fake-agents` stand in for claude / codex / …: scan, custom agents, permission flags, split / parallel, ask approvals, timeouts, cancel killing the process group, HTTP / SSE, the root-layout proxy).
