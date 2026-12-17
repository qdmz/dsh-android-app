English | [简体中文](README.md)

# DSH Mobile (Android)

A native Android client for [DeepSeek Harness (DSH)](https://github.com/WNLUO/dsh-mobile-plugin), built with Kotlin, Jetpack Compose and Material 3.
Pair your phone with DSH running on your computer or server over an end-to-end encrypted channel, then chat, approve tool calls, and manage plugins, model channels, MCP servers, skills, host settings, schedules, workspaces and Git — all from the app.

## Screenshots

> Taken on a real Android phone with early versions (v1.0.0 / v1.0.1); the current UI may differ slightly. Computer names and addresses are redacted. The early builds shown here were in Chinese — English UI is complete as of v1.0.4.

| Navigation drawer | Chat (Markdown) | Plugins · running modules | Plugin market |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/01-drawer.jpg" width="200" alt="Navigation drawer"> | <img src="docs/screenshots/02-chat.jpg" width="200" alt="Chat"> | <img src="docs/screenshots/03-plugins-installed.jpg" width="200" alt="Plugins"> | <img src="docs/screenshots/04-plugin-market.jpg" width="200" alt="Plugin market"> |
| **Mobile plugin · self-update** | **DeepSeek account** | **New custom channel · fetch models** | **Install a skill** |
| <img src="docs/screenshots/05-mobile-plugin-update.jpg" width="200" alt="Mobile plugin"> | <img src="docs/screenshots/06-deepseek-account.jpg" width="200" alt="DeepSeek account"> | <img src="docs/screenshots/07-custom-channel.jpg" width="200" alt="Custom channel"> | <img src="docs/screenshots/08-install-skill.jpg" width="200" alt="Install skill"> |

## Download

- Latest APK: <https://github.com/qdmz/dsh-android-app/releases/latest> (each release ships `dsh-android-X.Y.Z.apk`, `*.apk.sha256` and `latest.json`)
- CI artifacts for every commit: **Actions** tab → run → Artifacts

Requires Android 8.0 (API 26) or later. Allow "install unknown apps" when installing.

**In-app update (since 1.0.2):** *App settings → Check for updates* queries GitHub Releases, shows the release notes, downloads the APK (falls back to China-friendly mirrors when the direct download is slow or fails; selectable under *Download route*), verifies size and the `.sha256` asset, then hands it to the system installer. Optionally checks silently on launch (at most once a day). All release APKs are signed with the same key, so updates install over the previous version.

## Requirements (host side)

- DeepSeek Harness (`@deepseek-ai/dsh`, e.g. 0.2.3-alpha.3) running on a computer/server with **dsh-mobile-plugin** installed and remote access (relay or LAN) enabled.
- **Start DSH with a profile** (`dsh web …`). When started headless via `node host.js` / the `dsh-mobile-plugin` command, DSH has no profile context and automatically disables the **settings service, plugin manager and hot reload** — host settings, channel editing, default models, MCP servers and plugin install/enable then fail (the app shows the fix steps). Fix:

```bash
npm i -g @deepseek-ai/dsh                          # same generation as the plugin
dsh plugin --profile web add dsh-mobile-plugin     # skip if already installed
dsh web --no-open --port 3080 \
  --patch ~/.dsh/profiles/web/node_modules/dsh-mobile-plugin/cordis.patch.yml \
  --patch ~/.dsh/profiles/web/node_modules/dsh-mobile-plugin/cordis.mobile-host.yml
```

  Keep the same `DSH_HOME` (pairing and sessions live there; no re-pairing). If DSH already runs via `dsh web`, check `~/.dsh/profiles/<profile>/cordis.patch.yml` for rows that set `settings`, `config-editor` or `plugin-manager` to `disabled: true`.
- **API keys for custom channels:** the mobile protocol never sends keys to the host. Append `OFM_<CHANNEL_ID_UPPERCASE>_KEY=sk-…` to `~/.dsh/.env` (or `.env` under your custom `DSH_HOME`) and restart DSH. When creating a channel in the app you can enter the key so the *phone* fetches the model list; after saving, the app gives you the exact line to copy.

## Pairing

1. On the computer, enable **Remote control** in the dsh-mobile-plugin panel and configure a relay URL or LAN access.
2. The panel shows a pairing QR code (on headless servers run `dsh-mobile-plugin-pair` to print the QR code and invite text).
3. In the app: tap **Scan to pair**, or paste the `dshpair://v1?data=…` invite text (opening a `dshpair://` link or sharing that text to the app also works).
4. Each QR code is single-use; the host rotates the ticket after pairing.

Connection order: LAN/direct addresses first, provider HTTP routes next, relay as fallback. Routes can be refreshed, added, switched and probed under *Devices & links*.

## Features

> **v1.0.8:** hotfix for the USE_BIOMETRIC permission error on Credentials (permission added; falls back to screen-lock confirmation when biometrics are unavailable; clear message when no screen lock is set).
>
> **v1.0.4:** fixes the blank built-in browser (the loopback proxy dropped unwritten response bytes when the host closed the pipe; the web UI now requires the local port to equal the computer's web port), shows a diagnostic page on failure (HTTP code · host error code · endpoint · copy diagnostics) plus a loading indicator, and completes the English UI across all screens, including error explanations and diagnostics.
>
> **New in v1.0.3:** offline cache per host (sessions and messages readable offline, reading position remembered), edit / withdraw / steer queued messages, steer/queue marks on rows, end-of-run summary card, dedicated default-model picker with read-back verification, host speech recognition with phone fallback, home-screen widget, side question / team mode / schedule details / Git overview / move session, and write confirmation plus live JSON validation in the API console.

| Area | What you can do |
| --- | --- |
| Offline cache | Session list and the latest 200 messages per session stored on the phone, keyed by host instanceId; shown with a timestamp when offline and refreshed when back online; reading position per session; size and clear under *App settings → Offline cache*; cleared automatically on unpair |
| Home-screen widget | Host connection status, running / waiting counts, 4 most recent sessions (approvals and running first); tap the title to open the app or a session to jump into it; refreshed live while the app runs, every 30 min or on add otherwise, cache shown when the host is unreachable |
| Overview | Host online status, running / waiting sessions, today's tokens and turns, missing-module warnings with fix steps, shortcuts, quick host switcher |
| Sessions | List (pinned, running / approval / error / done badges, live refresh), title/folder search + host full-text search, new (workspace / agent preset), rename, pin, archive / restore, clear archived, fork, **move to another workspace** |
| Chat | **Queued messages: edit / withdraw / steer now** (session/queue/update), "steered / queued" marks on sent rows, **end-of-run summary card** (changed files with line counts and diffs, artifact status, did / saw / unfinished / outbound count), **side question** (explains honestly when the plugin doesn't support it), **team mode** toggle, SSE streaming, live steps (args / output / diffs / thinking), Markdown with code highlighting and tables, images, delivered files, approval and question cards, plan review, queue / steer while running, stop, resend, reconnect with backoff, **voice input** (host recognition via voice/transcribe first, phone recognizer as fallback; selectable in settings), **background jobs strip** (cancel), run timeline |
| Attachments | Images (auto-compressed, chunked upload), any file uploaded to the host inbox; v3 binary chunks with v2 fallback |
| Subagents | List, view messages, follow-up prompts (text + images), interrupt |
| Workspaces & files | Workspace CRUD, directory picker, file browser and preview, save to phone, upload, create / rename / delete, pause plugin writes, inbox |
| Git | **Repository overview** (git/overview), status, diffs, stage / unstage, commit, **AI commit message**, push, history, branches, multiple repos, GitHub PRs (checks, comments, ready, merge) |
| Built-in browser | Opens host-local ports (e.g. a dev server on 5173) or the **DSH web UI** (one-time login token) through the encrypted `/preview` byte pipe via an in-app loopback proxy; address bar, port picker, back / forward / reload |
| Plugins | Installed bundles (enable / disable, docs, versions & updates, uninstall, npm registry), running modules (read-only fallback with clear reasons when the plugin manager is down), community market search & install, install by package / git spec, mobile plugin self-update card |
| Models & channels | Channels (custom / external; read-only provider list when the settings service is missing), create / edit / delete custom channels with API key field and host- or phone-side model discovery, import the official channel, model capabilities, **global default-model picker** (locates the single confirmed storage spot in host settings at runtime, writes, reads back to verify and restores on mismatch; read-only with an explanation when it can't be confirmed), advanced model settings, providers, DeepSeek account (profile + balance, read-only) |
| MCP servers | List, add / edit (stdio command + args + env, or Streamable HTTP URL + headers), enable / disable, delete — written to the host's `mcp-manager.servers`, effective immediately |
| Skills | List, rendered SKILL.md view, **install** from URL / GitHub folder / zip / pasted markdown, edit, disable (move to trash) / restore |
| Host settings | Every settings namespace with typed controls, path-based set / unset with optimistic revisions, secret slot status |
| Schedules | List, pause / resume, run now, delete, history, **details** (schedule/view), create / edit (interval, daily, weekly, cron, at, delay, RRULE) |
| Agent presets | View, copy, delete, set default |
| Devices & links | Host info, routes, host status, multi-host switching, unpair, revoke paired devices, relay / LAN configuration and diagnostics, inbox cleanup, narration |
| Other | Share to app (new chat / upload to a workspace), tablet & landscape two-pane layout with navigation rail / permanent drawer, orientation and layout settings, language (简体中文 / English, coverage growing), notification categories (approvals / completions / subagents), usage statistics with charts, API console for any contract endpoint (write confirmation for POST, live JSON validation and formatting, paste full paths with automatic query splitting) |

**Not implemented (host doesn't support it yet):** "always allow" approval rules — `approval/rules` is listed in the plugin's permission table but no route is registered (checked in plugin 0.5.144 and 0.5.188), and `approval/respond` only accepts `allowed-once` / `rejected`. Side questions are wired, but the plugin currently always answers `side-question-unsupported`; the app says so instead of faking it. Streaming voice (`/voice/stream` WebSocket) is not used; whole-utterance transcription is.

## Plain DSH vs. the companion package (1.0.7+)

**With only DSH + the mobile plugin** you get: pairing and multiple hosts, sessions and chat (streaming, approvals, queue/steer, attachments, voice), subagents, workspaces and files, Git, plugins, models and channels, MCP server management, skills and agent presets, host settings, schedules, usage, the API console, the built-in browser, offline cache, notifications and the home-screen widget.

**Add the DSH Mobile Companion package on the DSH server** (`host-tools/companion`, one command, pick modules) for:

| Module | In the app | For the agent |
|---|---|---|
| `--credentials` | Credentials page: credential vault (phone only / server / both, biometric-protected, approvals and audit) | `mcp__credentials__list_sites` / `fill_login` (signs in inside the server browser without seeing passwords) |
| `--connectors` | Connectors page: connect, test, disconnect GitHub, Gmail, Google Drive, Aliyun Drive and add them to DSH | `mcp__github__*`, `mcp__gmail__*`, `mcp__gdrive__*`, `mcp__aliyundrive__*` |
| `--terminal` | Terminal page: server shell (tabs, key bar, copy/paste, font size, reconnect) without opening an SSH port | — |
| `--browser` (root) | Server browser page | `mcp__browser__*` (Playwright) |

```bash
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash -s -- --all
```

Without the package those pages show "needs the companion package" with copy-ready install commands instead of errors. The pure-Node modules also come as a no-root DSH plugin. See [host-tools/companion/README.en.md](host-tools/companion/README.en.md) (GitHub / Google OAuth client / Aliyun Open Platform setup, Baidu Netdisk feasibility).

## Server browser (1.0.6+)

Keeps a headed Chromium running on the Linux server that hosts DSH: watch, tap and type on it live from the app's **Server browser** page (sign in, solve captchas), while the DSH agent drives **the same browser with the same cookies** through Playwright MCP. Every port binds to 127.0.0.1 only; the phone reaches it through the encrypted preview channel.

One-line install on the server (Debian/Ubuntu/CentOS/Rocky/Alma/openEuler/EulerOS, x86_64/arm64):

```bash
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/server-browser/install.sh | sudo bash
# GitHub fallback: curl -fsSL https://raw.githubusercontent.com/qdmz/dsh-android-app/main/host-tools/server-browser/install.sh | sudo bash
# with the local proxy for the in-app browser's "Via DSH host" route: … | sudo bash -s -- --with-proxy
```

Then tap **Add Playwright MCP to DSH** on the Server browser page (or run `sudo dsh-browser register-dsh` on the server and restart DSH); new sessions get `mcp__browser__*` tools. Manage with `dsh-browser status|logs|restart|open|password|resolution|uninstall`. Details: [host-tools/server-browser](host-tools/server-browser/README.en.md).

## Permissions

| Permission | Why |
| --- | --- |
| `INTERNET`, `ACCESS_NETWORK_STATE` | Talk to the host (LAN / relay) and GitHub for updates |
| `CAMERA` | Scan the pairing QR code |
| `POST_NOTIFICATIONS` | Local notifications for approvals, completions and subagents (Android 13+) |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `WAKE_LOCK` | Optional "keep connected in background" service |
| `RECORD_AUDIO` | Voice input in chat (only when you tap the mic) |
| `REQUEST_INSTALL_PACKAGES` | Install app updates you downloaded in-app |

## Privacy & security

- Protocol v2: pairing is encrypted with a ticket-derived `pairKey` (HKDF-SHA256 + AES-256-GCM) and never falls back to plaintext. Every request afterwards uses per-device up/down/sig keys (encrypted envelope + HMAC over the ciphertext); private parameters travel in the encrypted `X-Dsh-Params` header; SSE frames and file chunks are encrypted individually.
- The relay only forwards traffic and cannot read it. (Built-in browser traffic is a raw byte pipe inside TLS to the relay, by contract design.)
- Device keys and credentials are stored in **EncryptedSharedPreferences** (Android Keystore) and excluded from backups.
- *App settings → Protocol self-test* checks the crypto against host test vectors byte by byte (also run in CI).
- All AI output (replies, plans, AI commit messages, questions, completion notifications) carries an **"AI-generated"** label.
- No analytics. The only third-party request is the optional GitHub Releases update check.

## Building from source

```bash
./gradlew :core:test            # protocol core (pure JVM): crypto vectors, pairing/envelope tests
DSH_PAIR_TEXT='dshpair://v1?data=...' ./gradlew :core:test --tests '*LiveHostTest*'   # optional live host test
./gradlew :app:assembleRelease  # needs the Android SDK
```

## CI & signing

`.github/workflows/android.yml` runs unit tests and builds a release APK on every push (uploaded as an artifact, with `.sha256` and `latest.json`).
Set the repository secrets `DSH_KEYSTORE_BASE64`, `DSH_KEYSTORE_PASSWORD`, `DSH_KEY_ALIAS`, `DSH_KEY_PASSWORD` to have `v*` tags signed with the release key and published as a GitHub Release automatically. Without them, CI signs with a temporary debug key (artifact only; it cannot install over release builds).

Release signing certificate (SHA-256): `DF:C4:62:C0:0F:3A:1C:0A:98:DD:C3:29:D9:81:2A:41:BF:F3:4E:16:38:59:CC:8E:CE:BB:6D:7A:BD:73:A0:13` (CN=DSH Mobile, O=qdmz, C=CN).

Project layout:

```
core/   Protocol core (Kotlin/JVM): Bytes, E2ee, Pairing, ApiClient (envelopes/signing/SSE/chunked download/v3 upload/WebSocket), PreviewProxy, Endpoints, Frames, SelfTest
app/    Android app: Compose UI, encrypted storage, event watcher & notifications, foreground service, in-app updater
```

## Credits

The backend contract comes from [WNLUO/dsh-mobile-plugin](https://github.com/WNLUO/dsh-mobile-plugin) (MIT). Some feature ideas were referenced from the author's HarmonyOS client and the DSH desktop app — only the feature ideas, no code was copied.

## License

MIT. Dependencies: OkHttp, kotlinx.serialization, Coil, AndroidX, ZXing Android Embedded (Apache-2.0).
