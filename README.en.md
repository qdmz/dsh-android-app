English | [简体中文](README.md)

# DSH Mobile (Android)

A native Android client for [DeepSeek Harness (DSH)](https://github.com/WNLUO/dsh-mobile-plugin), built with Kotlin, Jetpack Compose and Material 3.
Pair your phone with DSH running on your computer or server over an end-to-end encrypted channel, then chat, approve tool calls, and manage plugins, model channels, messaging channels, MCP servers, skills, host settings, schedules, workspaces and Git, and **start a group** of agents (Claude Code, Codex, Gemini CLI, Qwen Code, OpenCode, Pi and DSH) working on one goal — all from the app.

## Local testing

With JDK 17 and Android SDK 35, run `./gradlew :core:test :app:testReleaseUnitTest :app:assembleDebug` (`gradlew.bat` on Windows). Install `app/build/outputs/apk/debug/app-debug.apk` as DSH Debug (`com.qdmz.dsh.debug`). It installs alongside the release app and needs a separate pairing. The debug signing key is public; only use this build for testing.

## New here?

Start with the **[beginner guide](docs/beginner-guide.en.md)**: deploy the host
([Linux one-click script](scripts/install-linux.sh) / [Windows one-click script](scripts/install-windows.ps1))
→ install the app → pair by scan or album import → FAQ. On a computer? See [Desktop app (Windows / Linux)](#desktop-app-windows--linux).

## v1.1.19 Snapshot/pull fallback to the extension + stability fixes

- Snapshots and Git pull switch to the standalone dsh-mobile-devtools extension when the mobile plugin lacks them (404); only when neither exists does the app ask you to install it, with the command. The server-browser dev panel explains the 9222/9223 CDP port fix when it can't connect.
- The devtools-missing card includes the install command; Gitee / snapshot / local-file lists are hardened against duplicate-key crashes; Companion 1.0.10; CI checks Kotlin for unclosed comments.

## v1.1.18 Chat retries and offline drafts

- Retries keep the original message ID, images, steering mode and model selection. Offline drafts are isolated by host and parent session. Unassigned legacy drafts can be copied to the input field but are never sent automatically.
- Sending waits for all attachments. Large images are downsampled. Interrupted connections during Companion startup are now retried.

## v1.1.17 One-tap clone + SSH keys + GitHub Actions fix

- Gitee repo cards gain "Clone to workspace": clones into ~/code/<repo> on the host (SSH key first, HTTPS for public repos, private repos pop the public key to add); needs extension dsh-mobile-devtools 0.3.3.
- New drawer page "SSH keys": one host key each for Gitee/GitHub (generate/copy public key/fingerprint/test connection/platform SSH settings), plus manual GitHub repo clone on the page.
- GitHub Actions now go through the Companion local MCP channel (token in the encrypted vault), fixing the not-connected error on a real device.

## v1.1.16 Real-device feedback fixes

- Connectors: placeholder card prompting a Companion update when the host Companion lacks Gitee, instead of hiding the row (connecting Gitee needs the host Companion updated).
- Build: no more "jobId required" on entering the page; build kind matches the extension whitelist.
- Project memory: fix crash tapping Skills when duplicate skill names exist.
- Snapshots: snapshot-only 401 now points at the host snapshot patch/permissions, not a bogus invalid-credential claim.

## v1.1.15 Feature parity phases 1-3 + Gitee connector

- **Phase 1 part 2**: new drawer entries Database (read-only SQLite/MySQL/PostgreSQL, schema, CSV export, passwords via credential store) and Code search (host ripgrep, tap to locate line); server browser gains console/network/cookies panel and JS eval; Git panel completed with status/diff/add/commit/log and GitHub Actions (host plugin dsh-mobile-devtools 0.3.0).
- **Phase 2**: Project (detection, editable package/version/app name with auto-snapshot, 4 editor themes), Dependencies, Project memory (with skills), Subagent tasks, Remote build (log polling, artifact checks and download).
- **Phase 3**: Local files (sandbox + system-picker folders, editing, host transfer), Local code (search/preview/edit), offline drafts that queue on send failure and auto-send when back online.
- **Gitee connector**: connect with a personal token stored in the server vault; drawer Gitee page lists repos/PRs/issues; Gitee Go pipelines have no public OpenAPI, link-out only.
- Pages degrade with a clear notice when the host lacks devtools 0.3.0.

## v1.1.14 First-launch language picker + Chinese/English UI

- **Pick a language first**: on first launch (not paired, language never chosen), a language picker appears before the getting-started guide. The page itself is bilingual — two large buttons, 简体中文 / English, with the system-language option highlighted by default, plus a "Follow system" choice. The choice is persisted and the guide, pairing screen and the whole UI follow it immediately; existing users with a saved language preference never see it.
- **Full Chinese/English UI**: all four guide screens, pairing, settings, the drawer, every feature screen and error messages ship in both languages (in-place `L.t` pairs, `Tr` in core). Switch anytime in Settings → Language (Follow system / 简体中文 / English); it applies instantly, and on Android 13+ it also syncs the system per-app language setting.
- This release only adds the first-launch picker and completes the language mechanism; pairing protocol and signing are unchanged.
- **Git push confirmation**: Push on the Git Changes tab now fetches a repository preview first and asks for confirmation (branch → upstream, ahead count, behind/uncommitted warnings, bilingual). Never force-pushes, never auto-merges; non-fast-forward (host `REJECTED` / standalone plugin `NON_FAST_FORWARD`), remote-hook/protected-branch refusal (`PUSH_REJECTED`), no upstream and auth failure get actionable messages; success reports how many commits were pushed, and nothing-to-push reports already up to date.
- **Snapshot plugin docs synced**: guide screen 4 now covers the standalone `dsh-mobile-devtools` plugin (Snapshots & Pull, see below) with install commands in both languages; the one-click scripts gained an optional `--with-devtools` flag (Windows: `-WithDevtools`) that installs the tgz from the persistent `~/.dsh/packages/` directory into the profile and verifies the `bundles` registration.

## v1.1.13 Workspace snapshots & rollback + Git pull

- **Snapshots** (new "Snapshots" entry in the drawer's Work group; also reachable from a workspace's menu): pick a workspace to see its snapshots (newest first, auto/manual tag, time, file count), take one manually (optional label), diff a snapshot against the current workspace (file list A/M/D/R with +/- counts; tap a file for the line diff), and roll back in one tap (with confirmation explaining that files added since will be deleted and a pre-rollback snapshot is taken automatically). The automatic-snapshot switch and keep count (1–200, default on/20) are settable on the page; manual snapshots are never auto-deleted. Snapshots live in a shadow git repo on the host, never touching the workspace's own `.git`, and work for non-git workspaces too; automatic snapshots are taken before a message is sent from the phone.
- **Git pull**: a Pull button on the Git Changes tab, fast-forward only, never an automatic merge; it reports "already up to date" or how many files were updated. Dirty tree / no upstream / diverged / remote auth failure each get an actionable message.
- **Old-host degradation**: when the mobile plugin on the computer doesn't have the snapshot / Git pull endpoints yet (404), the app says the host version is too old and how to upgrade, without crashing; everything else keeps working.
- **Standalone plugin `dsh-mobile-devtools` (0.3.3, including SSH keys and cloning)**: snapshots/rollback + git pull/push now live in a standalone plugin that coexists with the mobile plugin, so daily mobile-plugin upgrades only replace that plugin and no longer overwrite the snapshot features; both share the same shadow snapshot store. Install: put the tgz in the persistent `~/.dsh/packages/` directory, then `dsh plugin --profile web add ~/.dsh/packages/dsh-mobile-devtools-0.3.3.tgz` (or run the one-click script with `--with-devtools`), make sure the package name is registered in `dsh.profile.bundles` in the profile `package.json`, restart DSH, and pull-to-refresh the app's extension page to install "Snapshots & Pull". The plugin is not on npm or a public release yet; keep the tgz safe.

## v1.1.12 Custom model / custom channel save fix

- **Root cause**: the host contract `/channels/save` requires `apiKey` when creating a channel (stored in the host credential vault), but the app never sent that field and even labelled the key optional, so creating a custom channel or importing one was always rejected with "API Key must not be empty" — adding a custom model could not be saved (editing existing channels was unaffected).
- **Fix**: the entered key is sent to the host inside the end-to-end encrypted envelope and stored in its credential vault; a key is required for new channels (Save stays disabled without one), blank when editing keeps the current key. The post-save "configure the key in .env manually" guide is removed.
- Other write paths (pairing, settings, favorites, extensions, file export, sync tickets) were audited; no similar missing contract field was found.

## v1.1.11 Security & compliance fixes (review remediation)

- **Release signing**: a release build without the release key now fails outright instead of falling back to the debug key (CI release signing unchanged).
- **Extensions**: the WebView now loads via a WebViewAssetLoader virtual HTTPS origin (one subdomain per extension), with `allowFileAccess` / `allowContentAccess` off and navigation outside the extension's origin blocked; bridge fetch may only reach the extension's own service (its slug or a service declared in the catalog) — anything else is refused. Reinstall an extension once to refresh its service allowlist.
- **Cleartext HTTP tightened**: the blanket `usesCleartextTraffic` manifest flag is gone. The system config cannot express LAN ranges or dynamic paired hosts, so the check lives in code (`CleartextPolicy`): host connections allow HTTPS anywhere, HTTP only to private/local/intranet hosts or registered pairing candidates; public cleartext is never requested. LAN-IP and HTTPS-domain pairing are unaffected.
- **Update verification**: the APK SHA-256 now comes only from the api.github.com asset digest, never from a third-party mirror's checksum file or a mirrored latest.json; if no checksum can be fetched, the download aborts. Mirrors may still serve the APK itself.
- **Privacy policy**: new [docs/privacy-policy.md](docs/privacy-policy.md) (Chinese/English, same wording as HarmonyOS), linked from the About screen.
- **Lint**: Error-severity release lint issues now block the build; CI runs lintRelease.
- Deferred: store-specific channel builds, the specialUse foreground-service Play declaration, and the security-crypto migration.

## v1.1.10 DeepSeek account balance display fix

- Topped-up / granted balances on "Models & channels → DeepSeek account" used to show the host's raw decimal string after the ¥ sign (`¥0E-16`, `¥1.00000000`). They are now formatted as currency with 2 decimals (`¥0.00`, `¥1.00`).

## v1.1.9 "About" in the drawer

- The drawer's "More" group now has an "About" entry after "App settings" (same spot as the HarmonyOS drawer), opening a dedicated About screen: version / protocol, replay the getting-started guide, GitHub star, server companion guide, channels plugin, complaints & reports and the AI-content-label notice. The About group in Settings stays; both share the same content.

## v1.1.4 Getting-started guide + release signing

> ⚠️ From this version the APK is signed with the release key (cert SHA-256 `DF:C4:62:C0:…:A0:13`). Upgrading from 1.1.x requires **uninstalling once** and **pairing again**; later versions upgrade in place.

- First launch (not paired, not seen) shows a skippable 4-screen guide: what DSH is → one-line install on Linux/macOS or Windows (copy buttons, jsDelivr/GitHub fallback, run with a profile via `dsh web`) → open the pairing QR and scan or import from the album (LAN vs relay, common errors) → optional companion and message-channels plugin. "Start pairing" on the last screen opens pairing; replay from Settings → About or the pairing page.
- `install-linux.sh` now supports macOS and `curl … | bash`.

| <img src="docs/screenshots/v1.1.4/32-guide-intro-en-dark.png" width="200" alt="Guide 1 (dark)"> | <img src="docs/screenshots/v1.1.4/31-guide-install-en-light.png" width="200" alt="Guide 2 install"> |
|---|---|

## v1.1.3 Companion states + back to Overview

- Companion pages show a neutral "not installed" state with collapsible install commands; preview-pipe/relay failures are reported separately, and empty pipe replies are cross-checked against a control port.
- Overview is the start page after pairing; drawer switches keep Overview → target and Back returns to Overview.
- Session artifacts load their own messages, guards for entries without parameters, dark-mode heatmap fix, About shows versionCode.

## v1.1.2 Album pairing import + beginner guide

- **Import pairing code from album**: pick a QR screenshot from your album on the pairing screen (sampled decode, normal/inverted); device-sync screen likewise imports sync codes from album.
- Favorites export/import and save-to-Downloads now report a clear error instead of an NPE when a file can't be opened.
- Beginner guide (zh/en) and idempotent Linux/Windows one-click deploy scripts (see "New here?" above).

## v1.1.1 Navigation unification

- Drawer now includes Artifacts and Process-text entry, unified with Extensions / Favorites / Device sync; new screens got menu buttons in their top bars.
- Home quick entries now cover Extensions, Favorites, Artifacts, Groups, Agent management, Device sync, Process-text, API console, Devices and Agent presets.
- New global Artifacts screen (recent delivered files across sessions) and a Process-text guide screen.
- Fixed debug keystore committed to the repo, so CI builds without the release key keep a consistent signature and can install over each other.

## v1.1.0 additions

- **Extension host** (drawer "Extensions"): pulls the catalog from the host `extension/catalog`, downloads each package zip with sha256 verification, opens it in a WebView; bridge follows the authoring doc (fetch proxied via host `extension/data`, close/toast, write actions explicitly refused), theme variables injected.
- **Favorites offline library** (drawer "Favorites"): star chat messages, tags/notes, full-text search (SQLite FTS4), whole-library export/import backup, fully offline.
- **Process-text entry**: select text in other apps -> "Send to DSH", as a new chat or saved to Favorites.
- **Device sync** (drawer "Device sync"): preferences exported/imported via QR code (no credentials; hosts must be re-paired); one-time sync tickets can be claimed from the host.
- **Artifact file management**: `presentedFiles` in chat and file paths/links detected in message text become file cards with previews - html in an embedded WebView, mp4 in the built-in player, images full-screen, text/Markdown rendered, other types saved/shared/opened externally; the chat menu's "Session artifacts" aggregates the current session's files with live host status.

## Screenshots

**v1.0.13 UI + multi-agent groups** (soft blue-grey gradient, white 24dp cards, pill chips; light / dark):

| Start a group | Agents | Group progress · approval | Conclusion (dark) |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/v1.0.13/24-new-group-en-light.png" width="200" alt="Start a group"> | <img src="docs/screenshots/v1.0.13/23-agents-en-light.png" width="200" alt="Agents"> | <img src="docs/screenshots/v1.0.13/25-group-progress-light.png" width="200" alt="Group progress"> | <img src="docs/screenshots/v1.0.13/26-group-done-dark.png" width="200" alt="Conclusion"> |

Earlier versions:

> The v1.0.9 UI in light and dark, plus the v1.0.10 message-channel screens, the v1.0.11 QQ bot page / "running but not registered" notice and the v1.0.12 QQ page states. Images are rendered by the repo's Compose screenshot tests (Robolectric + Roborazzi) with sample data, not a live host. Early real-device photos (Chinese UI) are in [docs/screenshots/device-v1.0.1](docs/screenshots/device-v1.0.1).

| Overview | Sessions | Chat | Navigation drawer |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/v1.0.9/03-home-en-light.png" width="200" alt="Overview"> | <img src="docs/screenshots/v1.0.9/04-sessions-en-light.png" width="200" alt="Sessions"> | <img src="docs/screenshots/v1.0.9/05-chat-en-light.png" width="200" alt="Chat"> | <img src="docs/screenshots/v1.0.9/02-drawer-en-light.png" width="200" alt="Drawer"> |
| <img src="docs/screenshots/v1.0.9/03-home-en-dark.png" width="200" alt="Overview (dark)"> | <img src="docs/screenshots/v1.0.9/04-sessions-en-dark.png" width="200" alt="Sessions (dark)"> | <img src="docs/screenshots/v1.0.9/05-chat-en-dark.png" width="200" alt="Chat (dark)"> | <img src="docs/screenshots/v1.0.9/02-drawer-en-dark.png" width="200" alt="Drawer (dark)"> |
| **App settings (appearance / about)** | **Settings (dark)** | **Companion install guide** | **Tablet two-pane (Chinese UI)** |
| <img src="docs/screenshots/v1.0.9/06-settings-en-light.png" width="200" alt="Settings"> | <img src="docs/screenshots/v1.0.9/06-settings-en-dark.png" width="200" alt="Settings dark"> | <img src="docs/screenshots/v1.0.9/07-credentials-install-en-dark.png" width="200" alt="Companion install guide"> | <img src="docs/screenshots/v1.0.9/11-tablet-dark.png" width="200" alt="Tablet"> |

Message channels (v1.0.10):

| Channel list | Channel list (dark) | Plugin missing | Telegram with proxy (Chinese UI) |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/v1.0.10/13-msgchannels-en-light.png" width="200" alt="Message channels"> | <img src="docs/screenshots/v1.0.10/13-msgchannels-en-dark.png" width="200" alt="Message channels (dark)"> | <img src="docs/screenshots/v1.0.11/12-msgchannels-install-en-dark.png" width="200" alt="Install guide"> | <img src="docs/screenshots/v1.0.10/17-msgchannel-telegram-dark.png" width="200" alt="Telegram"> |

QQ bot page states (v1.0.12, Chinese UI: server plugin upgrade needed / generate QR / API error):

| Upgrade needed | Generate QR | API error (dark) | QR binding |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/v1.0.12/20-qqbot-upgrade-light.png" width="200" alt="Server plugin upgrade needed"> | <img src="docs/screenshots/v1.0.12/21-qqbot-generate-light.png" width="200" alt="Generate QR code"> | <img src="docs/screenshots/v1.0.12/22-qqbot-error-dark.png" width="200" alt="API error (dark)"> | <img src="docs/screenshots/v1.0.12/18-qqbot-bind-light.png" width="200" alt="QR binding"> |

QQ bot and probe notices (v1.0.11, Chinese UI):

| QQ QR / manual binding | QQ bound · settings (dark) | Running but not registered | Running but not registered (dark) |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/v1.0.11/18-qqbot-bind-light.png" width="200" alt="QQ QR binding"> | <img src="docs/screenshots/v1.0.11/19-qqbot-bound-dark.png" width="200" alt="QQ bound (dark)"> | <img src="docs/screenshots/v1.0.11/12b-msgchannels-not-registered-light.png" width="200" alt="Running but not registered"> | <img src="docs/screenshots/v1.0.11/12b-msgchannels-not-registered-dark.png" width="200" alt="Running but not registered (dark)"> |

## Download

- Latest APK: <https://github.com/qdmz/dsh-android-app/releases/latest> (each release ships `dsh-android-X.Y.Z.apk`, `*.apk.sha256` and `latest.json`)
- CI artifacts for every commit: **Actions** tab → run → Artifacts

Requires Android 8.0 (API 26) or later. Allow "install unknown apps" when installing.

**In-app update (since 1.0.2):** *App settings → Check for updates* queries GitHub Releases, shows the release notes, downloads the APK (falls back to China-friendly mirrors when the direct download is slow or fails; selectable under *Download route*), verifies size and the `.sha256` asset, then hands it to the system installer. Optionally checks silently on launch (at most once a day). All release APKs are signed with the same key, so updates install over the previous version.

## Desktop app (Windows / Linux)

The `desktop/` folder of this repo builds **DSH Desktop** (Compose Multiplatform, reusing the `core/` protocol layer and most of the UI) with the same features as the Android app. It is released separately (tag `desktop-vX.Y.Z`, release title "DSH 桌面版") and is **not** the release marked Latest — Latest is always the Android APK. Details: [desktop/README.md](desktop/README.md) (Chinese), changes: [desktop/CHANGELOG.md](desktop/CHANGELOG.md), feature-by-feature comparison with Android (aligned / platform substitute / missing / unverified): [desktop/PARITY.md](desktop/PARITY.md) (Chinese).

Current version: [desktop-v0.5.1](https://github.com/qdmz/dsh-android-app/releases/tag/desktop-v0.5.1)

DSH Desktop running on Linux (Ubuntu / XFCE, connected to a host; UI shown in Chinese):

| Overview | Sessions | Connectors |
| --- | --- | --- |
| <img src="docs/screenshots/desktop-v0.2.0/dsh-desktop-linux-overview.png" width="420" alt="DSH Desktop on Linux - overview"> | <img src="docs/screenshots/desktop-v0.2.0/dsh-desktop-linux-sessions.png" width="420" alt="DSH Desktop on Linux - sessions"> | <img src="docs/screenshots/desktop-v0.2.0/dsh-desktop-linux-connectors.png" width="420" alt="DSH Desktop on Linux - connectors"> |

More screenshots (groups, workspace & files, terminal, app settings) are in [desktop/README.md](desktop/README.md) (Chinese).

| System | File to download |
| --- | --- |
| Windows 10 / 11 x64 | [`DSH-Desktop-0.5.1-windows-x64.msi`](https://github.com/qdmz/dsh-android-app/releases/download/desktop-v0.5.1/DSH-Desktop-0.5.1-windows-x64.msi) (recommended); or the `-setup.exe` installer, or the `-portable.zip` |
| Ubuntu / Debian / UOS / Deepin x64 | [`dsh-desktop_0.5.1_amd64.deb`](https://github.com/qdmz/dsh-android-app/releases/download/desktop-v0.5.1/dsh-desktop_0.5.1_amd64.deb) |
| Fedora / RHEL / openSUSE x64 | [`dsh-desktop-0.5.1.x86_64.rpm`](https://github.com/qdmz/dsh-android-app/releases/download/desktop-v0.5.1/dsh-desktop-0.5.1.x86_64.rpm) |
| Other Linux x64 | `DSH-Desktop-0.5.1-x86_64.AppImage` or `DSH-Desktop-0.5.1-linux-x64.tar.gz` (no install) |

All packages bundle a Java runtime. Verify downloads with `SHA256SUMS.txt` (Linux: `sha256sum -c SHA256SUMS.txt --ignore-missing`).

- **Windows install / uninstall**: double-click the `.msi` (per-user, no admin needed). It is not code-signed yet; if SmartScreen warns, choose *More info → Run anyway*. Uninstall from *Settings → Apps → Installed apps*. Data lives in `%APPDATA%\DSH-Desktop` and is kept on uninstall; delete it manually to wipe everything.
- **Linux install / uninstall**: `sudo apt install ./dsh-desktop_0.5.1_amd64.deb` (or `sudo dnf install ./dsh-desktop-0.5.1.x86_64.rpm`); it installs to `/opt/dsh-desktop` and adds DSH-Desktop to the app menu. Uninstall with `sudo apt remove dsh-desktop` (or `sudo dnf remove dsh-desktop`). Data: `~/.config/dsh-desktop`.
- **Chinese text shows as boxes on Linux**: install a CJK font, e.g. `sudo apt install fonts-noto-cjk` (Fedora: `sudo dnf install google-noto-sans-cjk-fonts`), then restart the app.
- **First pairing**: enable remote control in the host's dsh-mobile-plugin panel to show the QR code, then on the desktop pairing page either paste the `dshpair://` invite text, use *Scan a QR code on screen* (screen capture), *Recognize from an image file*, or drag a QR screenshot into the window. Each code is single-use; the desktop app and your phone pair independently.
- Since 0.2.0: *Local files* and *Local code* browse and search this computer's folders directly, with upload to / download from the host; *Clip to DSH* sends clipboard text to a new chat or saves it to Favorites.
- Since 0.3.0: the **terminal** runs inside the window (JediTerm, tabs, reconnect with replay); the **server browser** display is shown and controlled inside the window (built-in VNC client, address bar, back / forward, Chinese text input, copy selection); viewing credentials requires **Windows Hello** or a **desktop protection password**; the companion supports **multiple devices** (Companion 1.0.11: run `sudo dsh-companion add-device` on the server and enter the code in the desktop app to use it alongside your phone).
- Since 0.4.0: **extension pages and the browser page open inside the window** (embedded Chromium via JCEF). Chromium is not in the installer: the first time you open an embedded page, click *Download and enable* (about 150–165 MB, domestic mirrors first, SHA-256 checked; about 460 MB on disk after unpacking). You can keep using the system browser instead. The browser page's *Public sites via DSH host* switch changes the route instantly. Known issue: popup menus / dialogs drawn above the page area may be hidden behind it.
- Since 0.5.0: popup menus / dialogs are no longer hidden behind the embedded page area or the terminal (popups use separate top-level windows; set `DSH_LAYERS=COMPONENT` to revert if something looks wrong); the browser page has bookmarks, history and recent sites; adjustable terminal font size; the tray tooltip shows running / pending counts and the tray menu lists recent sessions; UI text says "this device" instead of "phone"; 62 protocol-level end-to-end checks passed.
- Since 0.5.1: when the host has no speech recognition service, **on-device offline recognition** (Vosk, free; first use downloads the engine, about 25 MB, plus a Chinese or English model, about 40 MB; domestic mirrors first, SHA-256 checked); chat images are **compressed** before sending with the same limits as Android (plus EXIF rotation and kept transparency), and **Ctrl+V pastes screenshots**; on Windows the local key is protected with **DPAPI** (old data migrates automatically; `DSH_DPAPI=off` reverts).
- Differences from Android (platform substitutes: widget → tray tooltip, text-selection menu → clipboard helper + drag and drop, fingerprint → Windows Hello / desktop password, background service → tray, QR scanning → screenshot / image file) and what is still missing: see [desktop/PARITY.md](desktop/PARITY.md).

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

**Release highlights**

- **v1.0.13:** **multi-agent groups** + **Agents** page + a new look. *Start a group* bottom sheet (Sessions top bar / New-session dialog / Groups page): write a goal → *Split the work* (the lead splits it into N parts, each member does one, the lead sums up) or *Each answers* (members can't see each other; the lead merges one conclusion) → pick enabled agents → per-member permission (auto edit / ask each time / read-only) → folder → Start. The *Group* page shows a card per member (status, live output, Allow / Reject for plans), the final conclusion, and Cancel (kills the whole process group). *Agents* (drawer → Host): scans the server for Claude Code / Codex CLI / Gemini CLI / Qwen Code / OpenCode / Pi / DSH (version · local · command available, enable switch, default permission, a hello test) and adds custom agents (any command template, or an OpenAI-compatible HTTP endpoint; secrets stay in the server vault). Needs companion 1.0.8 with `--agents`; when it's missing or old the app shows the install / upgrade command, and plain DSH can still start a DSH-only "group" (a new session). Every screen moves to the soft blue-grey gradient, white 24dp cards, pill chips / dropdowns and 56dp primary buttons (light + dark).
- **v1.0.12:** fixes the QQ bot page showing only "loaded, but not configured" with no QR code or form when the server's channels plugin is old (0.2.0 / 0.2.1): the app reads the plugin version and feature flags and shows "server plugin needs 0.2.2+" with a copyable upgrade command; the AppID / AppSecret form is always shown once the official plugin is loaded; the QR section has a "Generate QR code" button with the real error and Retry on failure; status words are localized. Companion plugin 0.2.3's installer handles the `/opt/dsh-mobile` + `DSH_MOBILE_PROFILE_NODE_MODULES` layout.
- **v1.0.11:** fixes the Message channels screen showing `service-unknown` and telling you to install into `web` when DSH runs another profile (e.g. the headless mobile host's `mobile`): the install command is now plugin 0.2.2's script (detects the profile) plus a manual command; the probe tells "not loaded / loaded but not registered / failed to load" apart and fills in the profile when it can; standby hosts say which DSH process runs the channels; no more hard-coded web profile in the text. New **QQ bot page** (official plugin @tencent-connect/dsh-qqbot, needs channels plugin 0.2.2): QR binding (drawn on the phone, auto-polling) or write-only AppID / AppSecret, then @mention / streaming / access modes / pair codes / unbind, hot reload without restarting DSH.
- **v1.0.10:** **Message channels** screen for the DSH plugin [dsh-mobile-channels](https://github.com/qdmz/dsh-mobile-channels): capability probe (install command when the plugin is missing), channel list with enable switches, QR binding for WeChat ClawBot / Feishu / WeCom (QR rendered locally + PIN), per-channel config forms (write-only credentials), pair codes and access mode, IM approvals with Approve / Reject, logs and test send; channel types come from the plugin, so new ones appear automatically.
- **v1.0.9:** UI redesign — one Material 3 design system (calm indigo primary, cool neutral surfaces, full light/dark tonal schemes, semantic colors, 8dp grid, 16dp cards), **dark mode** (*App settings → Appearance*: Light / Dark / System; optional wallpaper colors on Android 12+, off by default), new chat bubbles / code blocks / tool-call cards / pill input bar, grouped drawer, overview hero and stat cards, session status avatars, consistent banners / empty states / section headers; *About* links to the project (please star it ⭐), the companion guide and the channels plugin. No functional changes.
- **v1.0.8:** hotfix for the USE_BIOMETRIC permission error on Credentials (permission added; falls back to screen-lock confirmation when biometrics are unavailable; Android 9 and below use screen-lock confirmation directly; clear message when no screen lock is set).
- **v1.0.7:** the **DSH Mobile Companion** server package (one command, pick modules) + **credential vault** + **connectors** (GitHub / Gmail / Google Drive / Aliyun Drive) + **terminal** (PTY over the DSH encrypted channel); plain-DSH hosts are detected and get an install guide.
- **v1.0.6:** **server browser** — a headed Chromium on the server you watch and drive live from the phone, shared with the agent via Playwright MCP.
- **v1.0.5:** built-in browser rewrite (step status and timeout diagnostics, any URL, public sites via the phone or via the DSH host, bookmarks / history / find in page / desktop UA).
- **v1.0.4:** blank built-in browser fixed with a diagnostic page; complete English UI.
- **v1.0.3:** offline cache, edit / withdraw / steer queued messages, run summary card, default-model picker, host speech recognition, home-screen widget, side question / team mode and more.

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
| Built-in browser | Opens host-local ports (e.g. a dev server on 5173) or the **DSH web UI** (one-time login token) through the encrypted `/preview` byte pipe via an in-app loopback proxy; any URL (ports / private hosts via the computer, public sites via the phone or the DSH host's HTTP proxy), step status and timeout diagnostics, blank-page detection, back / forward / reload / stop, bookmarks, history, find in page, desktop UA, share |
| Server browser | (companion `--browser`) A headed Chromium on the server: live view, tap / type / scroll, address bar, resolution; one tap adds Playwright MCP to DSH so the agent shares the same browser and cookies |
| Credentials | (companion `--credentials`; phone-only entries work without it) Credential vault: site / user / password / TOTP / note with three storage modes (phone only / server / both), Android Keystore encryption + biometric or screen-lock check; the agent signs in via `fill_login` in the server browser without ever seeing passwords; phone-only secrets are released once after you approve on the phone; approvals and audit tabs |
| Connectors | (companion `--connectors`) GitHub, Gmail, Google Drive, Aliyun Drive: connect, test, disconnect, add to DSH in one tap; tokens live only in the server vault |
| Groups | (companion `--agents`) *Start a group*: goal, split / each-answers, who joins (enabled agents), per-member permission (auto edit / ask / read-only), folder; group page with member status and live output, plan approvals, conclusion, cancel; approval reminder when you're elsewhere; plain DSH can only bring DSH (a new session) |
| Agents | (companion `--agents`) Scan Claude Code / Codex CLI / Gemini CLI / Qwen Code / OpenCode / Pi / DSH; enable, default permission, test (hello + latency); custom agents: command template (`{prompt}` as an argument or via stdin, extra args for write / read-only, env vars with secrets in the server vault) or OpenAI-compatible HTTP (base URL / model / API key) |
| Terminal | (companion `--terminal`) Server shell over the DSH encrypted channel (xterm.js): tabs, key bar, copy/paste, font size, landscape, auto-reconnect with output replay — no SSH port needed |
| Appearance | Light / Dark / System switch, wallpaper colors on Android 12+ (off by default), Simplified Chinese / English, orientation, single-pane / two-pane layout |
| Message channels | (Needs the DSH plugin dsh-mobile-channels) WeCom / Feishu / WeChat ClawBot / DingTalk / Telegram / QQ…: channel list (status, enable switch, in/out counters, pending-approval badge, WeChat 24h window warning), add channel (types from the plugin's /info, new types appear automatically; QQ opens the official-plugin install guide), QR binding (rendered locally, auto-refreshed, WeChat PIN), config forms (write-only credentials: shown as "set", blank keeps them), access mode and one-time pair codes, IM approvals with Approve / Reject (3 s refresh) plus recent decisions, logs, test send, sessions (open in chat), delete; shows the install command instead of an error when the plugin is missing |
| About | Version, project link (GitHub — stars welcome ⭐), server companion guide, the channels plugin [dsh-mobile-channels](https://github.com/qdmz/dsh-mobile-channels) |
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
| `--agents` (1.0.8+) | Agents and Groups pages: multi-agent split / each-answers, permissions and approvals | — |
| `--browser` (root) | Server browser page | `mcp__browser__*` (Playwright) |

```bash
# all modules (credentials, connectors, terminal, agents/groups, server browser)
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash -s -- --all
# already installed: upgrade and add agents/groups (keeps installed modules, vault and pairing)
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash -s -- --agents
# only some modules (fresh install without arguments = --credentials --connectors --agents)
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash -s -- --credentials --terminal
# if jsDelivr is unreachable, use GitHub
curl -fsSL https://raw.githubusercontent.com/qdmz/dsh-android-app/main/host-tools/companion/install.sh | sudo bash -s -- --all
# without root: pure-Node modules install for your user (systemd --user or a background process)
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | bash -s -- --credentials --connectors --terminal
```

With a root install, group agents run as `--agent-user NAME` (default: the user before sudo; root if you ran the installer as root) — claude / codex / gemini / qwen / opencode / pi / dsh must be on that user's PATH and logged in.

Manage it with `dsh-companion status | restart | logs | reset-pairing | register-dsh | uninstall`. Every port binds to 127.0.0.1 only (hub 8932, terminal 8933, the root-install agents service 8934) and the phone reaches them through the encrypted preview channel; the app pairs with the companion automatically the first time you open one of its pages. Plugin form (no root, but the vault shares the agent's OS user, so isolation is weaker): install spec `github:qdmz/dsh-android-app#path:/host-tools/companion/plugin` from DSH web's Plugins page.

Without the package those pages show "needs the companion package" with copy-ready install commands instead of errors. The pure-Node modules also come as a no-root DSH plugin. See [host-tools/companion/README.en.md](host-tools/companion/README.en.md) (GitHub / Google OAuth client / Aliyun Open Platform setup, Baidu Netdisk feasibility).

## Messaging channels plugin (dsh-mobile-channels, managed in-app since 1.0.10)

To bring messages from WeCom / Feishu / WeChat ClawBot / DingTalk / Telegram / QQ into DSH sessions and push the replies back, use the companion DSH plugin [qdmz/dsh-mobile-channels](https://github.com/qdmz/dsh-mobile-channels) (pure Node, no root, no change to the mobile plugin).

**Deploy** (on the DSH computer / server, as the user that runs DSH, no sudo). The plugin must be in **the same DSH profile as the mobile plugin** (dsh-mobile-plugin) — not necessarily `web`: the headless mobile host defaults to `mobile`, the desktop app uses `desktop`. The install script detects it:

```bash
curl -fsSL https://github.com/qdmz/dsh-mobile-channels/releases/latest/download/install.sh | bash
# then restart DSH the way you normally start it (dsh web / dsh mobile / the mobile host service …)
```

Manual install: find the mobile plugin's profile with `ls -d ~/.dsh/profiles/*/node_modules/dsh-mobile-plugin`, then `dsh plugin --profile <name> add https://github.com/qdmz/dsh-mobile-channels/releases/download/v0.2.3/dsh-mobile-channels-0.2.3.tgz --config.strict-dep-builds=false`. `--config.strict-dep-builds=false` keeps newer pnpm versions from failing with `ERR_PNPM_IGNORED_BUILDS` on the Feishu SDK's dependencies. Daemon mode, uninstall and troubleshooting are in the plugin's README.

**In the app**: drawer *Host → Message channels*, or the *IM channels* shortcut on the overview. The app reaches the plugin's admin API `/api/dsh-channels/v1/*` through the mobile plugin's existing encrypted relay (`POST /api/mobile/v1/extension/data`, service `dsh-mobile-channels`):

- Outer `service-unknown` (the mobile plugin found no channels plugin in its own profile) → the app checks the running plugin list: not loaded → "Channels plugin required"; loaded but not registered (other profile / mounted via --patch / plugin 0.2.0) → "Plugin running but not registered"; failed → check the log. Each shows the install-script command plus a manual command (with the profile filled in when the app can tell). Registered but the API returns 404 → a hint to restart DSH. None shows as an error.
- QQ uses Tencent's official plugin: the *QQ bot* card opens its setup page — bind by QR or with AppID / AppSecret (plugin 0.2.2+ writes through the official plugin's own config API, hot reload, no restart); install commands only show when the running DSH hasn't loaded it, and an upgrade command when the server plugin is older than 0.2.2. If the mobile plugin lives outside a profile (e.g. `/opt/dsh-mobile`, unit `dsh-host`), the service needs `DSH_MOBILE_PROFILE_NODE_MODULES=<DSH_HOME>/profiles/<profile>/node_modules`; plugin 0.2.3's installer detects this and prints the fix.
- Since plugin 0.2.1 only one DSH process per machine runs the channels; the app shows which one (pid / profile) when this one is on standby.
- Channel types all come from the plugin's `/info`, so new types show up in *Add channel* automatically; known types (WeCom, Feishu, WeChat ClawBot, QQ, DingTalk, Telegram, Yuanbao) get their own icon and form, others a key/value editor.
- Credentials are write-only: the host only reports which fields are set; the app neither stores nor shows them.
- Since plugin 0.2.0: DingTalk (AppKey / AppSecret / optional robotCode) and Telegram (bot token; on mainland-China servers set a proxy in the channel config — http / https / socks5 / socks5h, credentials are masked as ***@host:port).
- Writes (config, enable/disable, approvals) need write permission (`files.write`) for this phone in DSH's device manager.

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
| `USE_BIOMETRIC` | Unlock the credential vault and approve credential requests (falls back to the screen lock) |
| `REQUEST_INSTALL_PACKAGES` | Install app updates you downloaded in-app |

## Privacy & security

- Protocol v2: pairing is encrypted with a ticket-derived `pairKey` (HKDF-SHA256 + AES-256-GCM) and never falls back to plaintext. Every request afterwards uses per-device up/down/sig keys (encrypted envelope + HMAC over the ciphertext); private parameters travel in the encrypted `X-Dsh-Params` header; SSE frames and file chunks are encrypted individually.
- The relay only forwards traffic: chat requests and responses are end-to-end encrypted. Session lists and workspace snapshots are encrypted too when every paired device supports it; otherwise they may be cached in plaintext. (Built-in browser traffic is a raw byte pipe inside TLS to the relay, by contract design.)
- Device keys and credentials are stored in **EncryptedSharedPreferences** (Android Keystore) and excluded from backups.
- *App settings → Protocol self-test* checks the crypto against host test vectors byte by byte (also run in CI).
- All AI output (replies, plans, AI commit messages, questions, completion notifications, run summaries, side-question answers, agent-group outputs and conclusions, artifacts) carries an **"AI-generated"** label (China's AI-generated content labeling measures / GB 45438-2025). Copying AI text (button or long-press selection) appends "(AI-generated)", except code-block copy; saved or shared text artifacts get an AI-generated notice line at the top, and images, JSON, archives and other formats that can't carry one show a notice before saving/sharing (also before exporting a session log). Please don't remove or alter these labels.
- We recommend using a model that has completed China's generative AI service filing (e.g. the official DeepSeek API) on your host; the app ships no model and trains none.
- Complaints & reports: qdmzhost@gmail.com or [GitHub Issues](https://github.com/qdmz/dsh-android-app/issues) (also under Settings → Complaints & reports); we respond within 1 business day and resolve within 15 business days.
- No analytics. The only third-party request is the optional GitHub Releases update check.

## Building from source

```bash
./gradlew :core:test            # protocol core (pure JVM): crypto vectors, pairing/envelope tests
DSH_LIVE=1 DSH_PAIR_TEXT='dshpair://v1?data=...' ./gradlew :core:test --tests '*LiveHostTest*'   # optional live host test
# other end-to-end tests (*LanTest, PreviewRouteTest, DshCompanionTest.liveHub) need their flag file in core/build/ and a reachable test host; otherwise they skip
./gradlew :app:assembleRelease  # needs the Android SDK
./gradlew :app:testDebugUnitTest -PdshScreenshots=true --tests '*ScreenshotTest*'   # UI screenshots (light/dark, sample data) → app/build/screenshots/*.png
```

The `Screenshots` workflow (push to a `ui-*` branch or run manually) renders the same set and uploads the PNGs as an artifact. UI code: `app/.../ui/theme` (design system: palette, semantic colors, spacing, shapes, type) and `ui/components` (shared scaffold, cards, banners, empty states, section headers).

## CI & signing

`.github/workflows/android.yml` runs unit tests and builds a release APK on every push (uploaded as an artifact, with `.sha256` and `latest.json`).
Set the repository secrets `DSH_KEYSTORE_BASE64`, `DSH_KEYSTORE_PASSWORD`, `DSH_KEY_ALIAS`, `DSH_KEY_PASSWORD` to have `v*` tags signed with the release key and published as a GitHub Release automatically. Without them, the release build fails outright instead of falling back to a debug key.

Release signing certificate (SHA-256): `DF:C4:62:C0:0F:3A:1C:0A:98:DD:C3:29:D9:81:2A:41:BF:F3:4E:16:38:59:CC:8E:CE:BB:6D:7A:BD:73:A0:13` (CN=DSH Mobile, O=qdmz, C=CN). After building, CI asserts via `apksigner verify --print-certs` that the APK's signing certificate fingerprint equals this value; on mismatch (e.g. the wrong keystore in Secrets) the job fails and no Release is published, so a package that cannot install over existing installs never ships.

Project layout:

```
core/   Protocol core (Kotlin/JVM): Bytes, E2ee, Pairing, ApiClient (envelopes/signing/SSE/chunked download/v3 upload/WebSocket), PreviewProxy, Endpoints, Frames, SelfTest
app/    Android app: Compose UI, encrypted storage, event watcher & notifications, foreground service, in-app updater
```

## Credits

The backend contract comes from [WNLUO/dsh-mobile-plugin](https://github.com/WNLUO/dsh-mobile-plugin) (MIT). Some feature ideas were referenced from the author's HarmonyOS client and the DSH desktop app — only the feature ideas, no code was copied.

## License

[MIT](LICENSE) (Copyright © 2026 qdmz). Dependencies: OkHttp, kotlinx.serialization, Coil, AndroidX, ZXing Android Embedded (Apache-2.0).
