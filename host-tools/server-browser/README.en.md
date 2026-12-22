English | [简体中文](README.md)

# DSH server browser

Keeps a **headed Chromium** running on the Linux server that hosts DSH:

- you watch, tap and type on it live from the **Server browser** page of the DSH Mobile app (1.0.6+), e.g. to sign in to sites, solve captchas or scan QR codes;
- the DSH agent drives **the same browser with the same cookies** through **Playwright MCP**, so any site you signed in to is already signed in for the agent.

Every port **binds to 127.0.0.1 only**. The phone reaches it through the dsh-mobile-plugin encrypted preview channel, so no firewall port needs to be opened.

## What gets installed

| Component | Address (local only) | systemd unit |
| --- | --- | --- |
| Virtual display Xvfb `:99` (TigerVNC Xvnc if x11vnc is unavailable) | — | `dsh-browser-xvfb` |
| Headed Chromium, persistent profile `/var/lib/dsh-browser/profile`, CDP | `127.0.0.1:9222` | `dsh-browser-chromium` |
| x11vnc (shared) | `127.0.0.1:5900` | `dsh-browser-vnc` |
| Viewer page (noVNC) + WebSocket⇄VNC + status/input API (`/api/status` …) | `127.0.0.1:6080` | `dsh-browser-web` |
| Playwright MCP (Streamable HTTP, attached to that Chromium over CDP) | `http://127.0.0.1:8931/mcp` | `dsh-browser-mcp` |
| Optional: local HTTP proxy (tinyproxy, or a built-in node proxy) | `127.0.0.1:8888` | `dsh-browser-proxy` |

All units hang off `dsh-browser.target`, start on boot and restart on crash. Programs live in `/opt/dsh-browser`, config in `/etc/dsh-browser/config.env`, browser data (cookies/logins) in `/var/lib/dsh-browser`; everything runs as the dedicated system user `dsh-browser`.

Auto-start (1.0.7+): the 6080 viewer has `dsh-browser-web.socket` (systemd socket activation), so if it was stopped, crashed or never started, the app's first connection starts it together with the display, VNC and Chromium; every unit has `Restart=always`. Re-run the installer to upgrade older installs.

Supports Debian / Ubuntu / CentOS / Rocky / Alma / openEuler / Huawei Cloud EulerOS on x86_64 and arm64 with systemd. The script detects apt / dnf / yum, downloads Chromium via Playwright when the distro has no package, and picks npm / Node / Playwright mirrors by speed test (npmmirror in mainland China). Takes about 3–10 minutes.

## One-line install

On the host server (as root / with sudo):

```bash
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/server-browser/install.sh | sudo bash
```

GitHub fallback if jsDelivr is unreachable:

```bash
curl -fsSL https://raw.githubusercontent.com/qdmz/dsh-android-app/main/host-tools/server-browser/install.sh | sudo bash
```

Also install the local proxy for the in-app browser's "Via DSH host" route (enter 8888 as the host proxy port in the app):

```bash
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/server-browser/install.sh | sudo bash -s -- --with-proxy
```

`install.sh` is a single file (program files are embedded); you can also download it and run `sudo bash install.sh [options]`. Re-running it upgrades/reinstalls and keeps the browser data.

Options:

| Option | Meaning |
| --- | --- |
| `--with-proxy [--proxy-port 8888]` | also install the local-only HTTP proxy |
| `--preset phone\|phone-hd\|tablet\|desktop` | resolution preset (default phone = 720x1560 @1.4, ≈514 CSS px wide, close to a phone layout) |
| `--resolution WxH --scale S` | custom resolution and scale |
| `--chromium auto\|system\|playwright` | where Chromium comes from |
| `--backend auto\|xvfb\|xvnc` | display backend |
| `--vnc-password ask\|<password>` | set a VNC password (none by default; VNC only accepts local connections anyway) |
| `--register-dsh[=path/cordis.patch.yml]` | write the MCP server into the DSH profile after install |
| `--mirror auto\|cn\|global` | download mirrors |
| `--start-url URL` `--lang zh-CN` `--no-mcp` `--with-wm` | start page, browser language, skip MCP, install openbox |

## Management

```bash
dsh-browser status                      # services and ports
sudo dsh-browser start|stop|restart
sudo dsh-browser logs [chromium|vnc|xvfb|web|mcp|proxy] [-f]
dsh-browser open https://example.com    # navigate the server browser
sudo dsh-browser password set|clear     # VNC password
sudo dsh-browser resolution 720x1560 1.4
dsh-browser mcp                         # MCP config for DSH / other clients
sudo dsh-browser register-dsh [path]    # write into the DSH profile (then restart DSH)
sudo dsh-browser unregister-dsh [path]
sudo dsh-browser uninstall [--purge]
```

## Letting the DSH agent use it

Either:

1. **One tap in the app (recommended)**: Server browser page → **Add Playwright MCP to DSH**. It writes `servers.browser` into the host's `mcp-manager` settings (Streamable HTTP, `http://127.0.0.1:8931/mcp`) and applies immediately, no restart. Requires DSH running with a profile (`dsh web …`, MCP manager loaded).
2. **Command line**: `sudo dsh-browser register-dsh` adds an `mcp-server-browser` entry (serverName `browser`) to `~/.dsh/profiles/web/cordis.patch.yml` (the original is backed up); then restart DSH.

New sessions get `mcp__browser__*` tools (open pages, click, type, screenshot, read the page structure …). Tool calls may need your approval in chat.

Example prompts:

- "Use the server browser (browser tool) to open https://news.ycombinator.com and put the top 10 titles and links in a table."
- "Use the browser tool to sign up at https://example.com (username xxx, email xxx). Stop and tell me at any captcha or SMS check; I'll handle it in the app's Server browser and say 'continue'."
- "I'm already signed in to xxx in the server browser. Use the browser tool to open the orders page and save the last 20 orders as CSV in the workspace."

Other MCP clients: `{"mcpServers":{"browser":{"url":"http://127.0.0.1:8931/mcp"}}}`, or stdio via `/opt/dsh-browser/bin/mcp-stdio`.

## Security

- CDP 9222, VNC 5900, viewer 6080, MCP 8931 and proxy 8888 **all bind to 127.0.0.1 only**; Xvfb runs with `-nolisten tcp`. Do not expose them with a firewall rule or reverse proxy: CDP and MCP mean full control of the browser.
- The phone connects through the dsh-mobile-plugin encrypted preview channel (the same one the in-app browser uses for computer ports); only paired devices can use it.
- The browser profile holds cookies for every site you signed in to — treat it as sensitive. Any program on the server that can reach 127.0.0.1 (including the DSH agent) can drive this browser.
- The local proxy listens on 127.0.0.1 only (tinyproxy additionally allows only 127.0.0.1 / ::1 and CONNECT to ports 443/563/80). Any local program can use it to reach the host's network.
- The optional VNC password is an extra layer; the real boundary is "loopback only + encrypted channel".

## Uninstall

```bash
sudo dsh-browser uninstall            # remove services and programs, keep browser data and config
sudo dsh-browser uninstall --purge    # also delete /var/lib/dsh-browser, /etc/dsh-browser and the dsh-browser user
```

Uninstall first removes the block `register-dsh` wrote into the DSH profile; an entry added from the app's one-tap button lives in `mcp-manager` settings and can be deleted in the app's MCP servers page. System packages (Xvfb, x11vnc, Chromium, fonts, tinyproxy) are left installed.

## Development

After changing `files/` or `uninstall.sh`, run `bash build.sh` to re-embed them into `install.sh`; `bash verify-payload.sh` checks the embedded payload and syntax (CI runs it too).
