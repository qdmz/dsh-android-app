# Beginner guide (zero to paired phone)

[简体中文](beginner-guide.md)

DSH Mobile = the Android app + DeepSeek Harness (DSH) running on your own
computer/server. The phone never talks to a model directly; it connects,
end-to-end encrypted, to your DSH. All addresses/keys below are placeholders.
**Never share your pairing code or API keys.**

## What you need

- An always-on Linux (Debian/Ubuntu easiest) or Windows 10/11 machine, ≥1 GB RAM for core features
- Node.js ≥ 22 (the one-click scripts install it)
- Android 8.0+ phone
- An API key for any OpenAI-compatible provider (configured in DSH, never sent through the phone)

## 1. Deploy the host

> **To connect the phone, DSH on the computer must have the official DSH mobile plugin
> `dsh-mobile-plugin`** (by WNLUO, <https://github.com/WNLUO/dsh-mobile-plugin>). Without it
> the phone can't connect. The one-click scripts install it for you; if DSH is already
> installed, see "Already have DSH? Just add the plugin" below.

> On first launch the app shows a 4-screen "Getting started" guide with copy buttons for every command; reopen it from Settings → About → Getting started.

**Linux (Debian/Ubuntu) / macOS**, as a normal user. One line:

```bash
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/scripts/install-linux.sh | bash
# if jsDelivr is blocked: curl -fsSL https://raw.githubusercontent.com/qdmz/dsh-android-app/main/scripts/install-linux.sh | bash
```

Or download and read it first (macOS needs Homebrew or Node ≥ 22; systemd/companion are Linux-only):

```bash
curl -fsSLO https://raw.githubusercontent.com/qdmz/dsh-android-app/main/scripts/install-linux.sh
bash install-linux.sh   # options: --port 3080 --systemd --with-companion
```

**Windows**, regular PowerShell (no admin needed). One line:

```powershell
irm https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/scripts/install-windows.ps1 -OutFile $env:TEMP\dsh-install.ps1; powershell -ExecutionPolicy Bypass -File $env:TEMP\dsh-install.ps1
```

Or in two steps:

```powershell
Invoke-WebRequest https://raw.githubusercontent.com/qdmz/dsh-android-app/main/scripts/install-windows.ps1 -OutFile install-windows.ps1
powershell -ExecutionPolicy Bypass -File .\install-windows.ps1
```

Both scripts are idempotent: install Node 22 if missing, `npm i -g @deepseek-ai/dsh`,
add `dsh-mobile-plugin` to the `web` profile, and generate a start script
(`~/start-dsh-mobile.sh` / `%USERPROFILE%\start-dsh-mobile.ps1`). Read the script before running it.

Manual equivalent:

```bash
npm i -g @deepseek-ai/dsh
dsh plugin --profile web add dsh-mobile-plugin
dsh web --no-open --port 3080 \
  --patch ~/.dsh/profiles/web/node_modules/dsh-mobile-plugin/cordis.patch.yml \
  --patch ~/.dsh/profiles/web/node_modules/dsh-mobile-plugin/cordis.mobile-host.yml
```

> Always start with a profile (`dsh web …`). Headless `node host.js` disables
> settings/plugin-manager/hot-reload, and the app's host management stops working.

### Already have DSH? Just add the plugin

```bash
dsh plugin --profile web add dsh-mobile-plugin     # replace web if you use another profile
dsh web                                            # stop the running DSH first, then restart with the profile
```

The plugin is registered as a profile bundle, so `dsh web` (= `dsh --profile web`) loads it
with no extra flags. Desktop users can also install `dsh-mobile-plugin` from DSH Settings → Plugins.
On a headless server, after enabling remote control, print the pairing QR code with the full path
(the plugin lives inside the profile, so `dsh-mobile-plugin-pair` is usually not on PATH):

```bash
~/.dsh/profiles/web/node_modules/.bin/dsh-mobile-plugin-pair
```

Provider API keys go in `~/.dsh/.env` (`OFM_<CHANNEL_ID_UPPER>_KEY=sk-…`), then restart DSH.
Optional Linux-only extras: Companion (credentials/terminal/agents) and server browser —
see `host-tools/`. Their ports bind 127.0.0.1 only; never expose them (or port 3080) to the internet.

Optional on any OS: the **Snapshots & Pull plugin `dsh-mobile-devtools`** (workspace
snapshots/rollback + git pull/push; a standalone plugin that coexists with the mobile
plugin, so mobile-plugin upgrades never overwrite it). It is not on npm or a public
release yet: put `dsh-mobile-devtools-0.3.3.tgz` in the persistent `~/.dsh/packages/`
directory on the computer (not a temp folder — profile reinstalls need it), then add it
to the profile and restart DSH:

```bash
dsh plugin --profile web add ~/.dsh/packages/dsh-mobile-devtools-0.3.3.tgz
```

Or re-run the one-click script with `--with-devtools` (Windows: `-WithDevtools`) to do
this automatically. Afterwards make sure `dsh-mobile-devtools` is listed in
`dsh.profile.bundles` in `~/.dsh/profiles/web/package.json` (sitting in `node_modules`
without that entry is never loaded); after restarting, pull-to-refresh the app's
extension page and install "Snapshots & Pull". Automatic snapshots are taken before a
message is sent from the phone (can be turned off on the Snapshots page), manual
snapshots are never auto-deleted, and a pre-rollback snapshot is always taken.

## 2. Install the app

Download the latest APK from [GitHub Releases](https://github.com/qdmz/dsh-android-app/releases/latest),
allow "install unknown apps", Android 8.0+. Later upgrades work in-app (Settings → Check for updates).

### Prefer a computer? Install DSH Desktop (optional)

Besides the phone app there is **DSH Desktop** for Windows and Linux with nearly the same features; it can be used alongside the phone (each pairs separately).

<img src="screenshots/desktop-v0.2.0/dsh-desktop-linux-overview.png" width="720" alt="DSH Desktop on Linux - overview">

Above: DSH Desktop on Linux connected to a host (UI in Chinese). More screenshots are in [desktop/README.md](../desktop/README.md) (Chinese).

1. Open the [desktop-v0.5.1 release page](https://github.com/qdmz/dsh-android-app/releases/tag/desktop-v0.5.1) (the release marked Latest at the top of the Releases list is the Android APK; the desktop one is titled "DSH 桌面版").
2. Download one file for your system:
   - Windows 10/11: `DSH-Desktop-0.5.1-windows-x64.msi`, double-click to install (no admin; if SmartScreen warns, choose *More info → Run anyway*);
   - Ubuntu / Debian / UOS: `dsh-desktop_0.5.1_amd64.deb`, then `sudo apt install ./dsh-desktop_0.5.1_amd64.deb`;
   - Fedora / RHEL: `dsh-desktop-0.5.1.x86_64.rpm`, then `sudo dnf install ./dsh-desktop-0.5.1.x86_64.rpm`;
   - No install: `-portable.zip` on Windows, `.AppImage` or `.tar.gz` on Linux.
3. Chinese text shows as boxes on Linux: `sudo apt install fonts-noto-cjk` and restart the app.
4. Uninstall: Windows *Settings → Apps*; Linux `sudo apt remove dsh-desktop` (or `sudo dnf remove dsh-desktop`). Pairing data in `%APPDATA%\DSH-Desktop` or `~/.config/dsh-desktop` is kept.
5. Pairing is the next step: the desktop app has no camera, so paste the invite text, use *Scan a QR code on screen*, or *Recognize from an image file* (or drag the QR screenshot into the window).
6. If your phone already uses the Companion (vault / terminal etc.), the desktop app can use it at the same time (Companion 1.0.11 or later; re-run the install command to upgrade): run `sudo dsh-companion add-device` on the server (no sudo for non-root installs) and enter the code shown on the desktop app's *Needs pairing* page within 10 minutes. Another already paired desktop app can also generate a code under *Companion devices* on its credentials page (the Android app has no such entry).
7. The desktop app asks you to verify before showing credentials: Windows Hello (fingerprint / face / PIN) on Windows; without Windows Hello, or on Linux, you set a *desktop protection password* the first time (stored only on this computer; resetting it also deletes the credential copies saved on this computer).
8. Since 0.4.0 extension pages and the browser page open inside the desktop window. The first time, you are asked to download the *embedded browser* component (about 150–165 MB, once; about 460 MB on disk after unpacking): click *Download and enable*. If you would rather not, click *Open in system browser* and it works as before.
9. Since 0.5.0 popup menus and dialogs are no longer hidden behind the web page area or the terminal; the browser page has bookmarks and recent sites, and the terminal font size is adjustable; after you close the window, the tray icon tooltip shows how many tasks are running / waiting, and the tray menu opens recent sessions directly. For how the desktop app differs from the phone app and what is still missing, see [desktop/PARITY.md](../desktop/PARITY.md) (Chinese).
10. Since 0.5.1: if the host has no speech recognition, clicking the chat microphone offers to download *on-device speech recognition* (free and offline; once, about 25 MB engine + about 40 MB Chinese or English model; Windows x64 / Linux x64 only), after which speech is transcribed on this computer and audio is not uploaded; in a chat you can press Ctrl+V to paste a screenshot as an image, and large images are compressed automatically; on Windows the local key that protects saved credentials is now protected by system DPAPI and migrates automatically on upgrade (to go back to 0.5.0, first run 0.5.1 once with the environment variable `DSH_DPAPI=off`).

## 3. Pair

1. Open DSH in a browser → Mobile plugin panel → enable remote control, set a relay
   address or LAN direct; a pairing QR code appears. Headless server: run
   `~/.dsh/profiles/web/node_modules/.bin/dsh-mobile-plugin-pair` in a terminal.
2. In the app: **Scan to pair**, or **Import pairing code from album** (v1.1.2+, for
   QR screenshots already on the phone), or paste the `dshpair://v1?data=…` invite text.
   On **DSH Desktop**: paste the invite text, use *Scan a QR code on screen* (when the code is shown on the same computer), or *Recognize from an image file* / drag the screenshot into the window.
3. Each code works once; the host rotates it after pairing. Treat codes like keys.
   **One computer can pair several phones**: each phone scans a code once; unpair any single phone from the device list in the plugin panel. (The Linux Companion extension still serves one phone at a time.)

LAN/direct routes are tried first, relay is the fallback; everything is protocol-v2
end-to-end encrypted. Manage routes under Devices & connections in the app.

## FAQ

- **Host settings/plugin pages unavailable?** DSH wasn't started with a profile — restart with the command above.
- **QR won't scan?** Enlarge it, import the screenshot from your album, or paste the invite text. Expired/used codes: refresh in the panel.
- **Paired but can't connect?** Check DSH is running, AP isolation on Wi-Fi, relay config; probe each route in Devices & connections.
- **Terminal/credentials say extension not installed?** That's the optional Linux Companion; after switching phones run `sudo dsh-companion reset-pairing` once.
- **Lost hosts after reinstalling the app?** Pairing credentials live in app-private storage; just re-pair. In-place upgrades keep them.
- **Upgrade the host?** Re-run the one-click script (keeps pairing), then restart DSH.
