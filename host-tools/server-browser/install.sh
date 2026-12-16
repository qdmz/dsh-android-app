#!/bin/bash
# DSH 服务器浏览器 —— 一键安装（Debian/Ubuntu/CentOS/Rocky/Alma/openEuler/华为云 EulerOS，x86_64 / arm64）
#
#   curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/server-browser/install.sh | sudo bash
#   # 带选项：... | sudo bash -s -- --with-proxy
#   # 或下载后：sudo bash install.sh [选项]
#
# 装好后服务器上常驻：
#   Xvfb :99（或 TigerVNC Xvnc）→ 有界面的 Chromium（固定 profile，CDP 127.0.0.1:9222）
#   x11vnc 127.0.0.1:5900 → 查看页/WebSocket 127.0.0.1:6080（DSH 移动端经加密预览管道打开）
#   Playwright MCP 127.0.0.1:8931/mcp（经 CDP 操作同一个 Chromium，给 DSH agent 用）
#   可选：仅本机 HTTP 代理 127.0.0.1:8888（App 内置浏览器「经 DSH 宿主」线路）
# 所有端口只绑 127.0.0.1，不对外开放。
#
# 选项：
#   --preset phone|phone-hd|tablet|desktop   分辨率预设（默认 phone = 720x1560 @1.4，网页约 514px 宽，接近手机布局）
#   --resolution WxH --scale S                自定义分辨率与缩放
#   --chromium auto|system|playwright         浏览器来源（默认 auto：有系统包用系统包，否则 Playwright 下载）
#   --backend auto|xvfb|xvnc                  显示方式（默认 auto：Xvfb+x11vnc，x11vnc 装不上则 Xvnc）
#   --vnc-password ask|<密码>                 给 VNC 设密码（默认不设，仅本机可连）
#   --with-proxy [--proxy-port 8888]          同时装仅本机 HTTP 代理（tinyproxy，装不上用内置 node 代理）
#   --with-wm                                 装一个轻量窗口管理器（openbox，可选）
#   --register-dsh[=cordis.patch.yml]         把 MCP 服务器写进 DSH profile（默认自动找 ~/.dsh/profiles/web）
#   --mirror auto|cn|global                   npm / Node / Playwright 下载源（默认 auto 测速选择）
#   --start-url URL  --lang zh-CN  --no-mcp  --uninstall  -y
set -euo pipefail

main() {

VERSION=1.0.6
# 路径可用环境变量覆盖（仅测试用）
PREFIX="${DSH_BROWSER_PREFIX:-/opt/dsh-browser}"
CONF_DIR="${DSH_BROWSER_CONF_DIR:-/etc/dsh-browser}"
STATE_DIR="${DSH_BROWSER_STATE_DIR:-/var/lib/dsh-browser}"
SVC_USER=dsh-browser
UNIT_DIR="${DSH_BROWSER_UNIT_DIR:-/etc/systemd/system}"
LINK_DIR="${DSH_BROWSER_LINK_DIR:-/usr/local/bin}"

PRESET=phone; RESOLUTION=""; SCALE=""
CHROMIUM_MODE=auto; BACKEND=auto; VNC_PW=""; WITH_PROXY=0; PROXY_PORT=8888; WITH_WM=0
REGISTER_DSH=""; MIRROR=auto; START_URL="about:blank"; BROWSER_LANG=zh-CN; WITH_MCP=1; DO_UNINSTALL=0

c_g=$'\e[32m'; c_y=$'\e[33m'; c_r=$'\e[31m'; c_b=$'\e[1m'; c_0=$'\e[0m'
[ -t 1 ] || { c_g=; c_y=; c_r=; c_b=; c_0=; }
say()  { echo "${c_g}==>${c_0} $*"; }
warn() { echo "${c_y}[!]${c_0} $*" >&2; }
die()  { echo "${c_r}[x]${c_0} $*" >&2; exit 1; }

while [ $# -gt 0 ]; do
  case "$1" in
    --preset) PRESET="$2"; shift ;;
    --resolution) RESOLUTION="$2"; shift ;;
    --scale) SCALE="$2"; shift ;;
    --chromium) CHROMIUM_MODE="$2"; shift ;;
    --backend) BACKEND="$2"; shift ;;
    --vnc-password) VNC_PW="$2"; shift ;;
    --with-proxy) WITH_PROXY=1 ;;
    --proxy-port) PROXY_PORT="$2"; WITH_PROXY=1; shift ;;
    --with-wm) WITH_WM=1 ;;
    --register-dsh) REGISTER_DSH=auto ;;
    --register-dsh=*) REGISTER_DSH="${1#*=}" ;;
    --mirror) MIRROR="$2"; shift ;;
    --start-url) START_URL="$2"; shift ;;
    --lang) BROWSER_LANG="$2"; shift ;;
    --no-mcp) WITH_MCP=0 ;;
    --uninstall) DO_UNINSTALL=1 ;;
    -y|--yes) ;;
    -h|--help) if [ -f "$0" ]; then sed -n '2,32p' "$0" | sed 's/^# \{0,1\}//'; else echo "选项说明见 https://github.com/qdmz/dsh-android-app/tree/main/host-tools/server-browser"; fi; exit 0 ;;
    *) die "未知选项 / unknown option: $1" ;;
  esac
  shift
done

[ "$(id -u)" = 0 ] || die "请用 root 运行：sudo bash install.sh / please run as root"
command -v systemctl >/dev/null && { [ -d /run/systemd/system ] || [ -n "${DSH_BROWSER_TEST:-}" ]; } || die "需要 systemd / systemd is required"

if [ "$DO_UNINSTALL" = 1 ]; then
  [ -x "$PREFIX/uninstall.sh" ] && exec bash "$PREFIX/uninstall.sh"
  die "没有找到已安装的 $PREFIX/uninstall.sh"
fi

case "$PRESET" in
  phone)    : "${RESOLUTION:=720x1560}"; : "${SCALE:=1.4}" ;;
  phone-hd) : "${RESOLUTION:=1080x2340}"; : "${SCALE:=2.1}" ;;
  tablet)   : "${RESOLUTION:=1200x1920}"; : "${SCALE:=1.5}" ;;
  desktop)  : "${RESOLUTION:=1280x800}"; : "${SCALE:=1}" ;;
  *) die "未知预设：$PRESET" ;;
esac
[[ "$RESOLUTION" =~ ^[0-9]{3,5}x[0-9]{3,5}$ ]] || die "分辨率格式应为 宽x高，如 720x1560"
[[ "$SCALE" =~ ^[0-9]+(\.[0-9]+)?$ ]] || die "缩放应为数字，如 1.4"

# ---------- 系统识别 ----------
. /etc/os-release 2>/dev/null || true
OS_ID="${ID:-unknown}"; OS_LIKE="${ID_LIKE:-}"; OS_VER="${VERSION_ID:-}"
ARCH=$(uname -m)
case "$ARCH" in x86_64|amd64) NODE_ARCH=x64 ;; aarch64|arm64) NODE_ARCH=arm64 ;; *) die "不支持的架构：$ARCH（仅 x86_64 / arm64）" ;; esac
if command -v apt-get >/dev/null; then PM=apt
elif command -v dnf >/dev/null; then PM=dnf
elif command -v yum >/dev/null; then PM=yum
else die "没有找到 apt / dnf / yum"; fi
say "系统：${PRETTY_NAME:-$OS_ID $OS_VER}（$ARCH，包管理 $PM）"

APT_UPDATED=0
pkg_install() { # 装一组包，全部失败才返回非零
  case "$PM" in
    apt) [ "$APT_UPDATED" = 1 ] || { DEBIAN_FRONTEND=noninteractive apt-get update -qq || true; APT_UPDATED=1; }
         DEBIAN_FRONTEND=noninteractive apt-get install -y -qq --no-install-recommends "$@" >/dev/null ;;
    dnf) dnf install -y -q "$@" >/dev/null 2>&1 ;;
    yum) yum install -y -q "$@" >/dev/null 2>&1 ;;
  esac
}
pkg_try() { # 逐个尝试，能装几个装几个；返回是否至少装上一个
  local ok=1 p
  for p in "$@"; do pkg_install "$p" 2>/dev/null && ok=0 || true; done
  return $ok
}
is_rhel_like() { case " $OS_ID $OS_LIKE " in *" rhel "*|*" centos "*|*" fedora "*|*" rocky "*|*" almalinux "*|*" ol "*) return 0 ;; esac; return 1; }

# ---------- 基础工具 ----------
say "安装基础工具…"
case "$PM" in
  apt) pkg_install ca-certificates curl tar xz-utils gzip procps || die "apt 安装基础工具失败" ;;
  *)   pkg_try ca-certificates curl tar xz gzip procps-ng shadow-utils util-linux >/dev/null || true
       command -v curl >/dev/null || die "curl 安装失败" ;;
esac
if [ "$PM" != apt ] && is_rhel_like && [ "$OS_ID" != fedora ]; then
  if ! rpm -q epel-release >/dev/null 2>&1; then
    say "启用 EPEL（Chromium / x11vnc / tinyproxy 在 EPEL）…"
    pkg_install epel-release || pkg_install "https://dl.fedoraproject.org/pub/epel/epel-release-latest-${OS_VER%%.*}.noarch.rpm" || warn "EPEL 未能启用，部分包可能装不上"
  fi
fi

# ---------- 下载源 ----------
probe_ms() { # 只有 HTTP 200 才算数，否则 99999
  local r; r=$(curl -o /dev/null -s -m 6 -w '%{http_code} %{time_total}' "$1" 2>/dev/null || true)
  case "$r" in 200\ *) echo "$r" | awk '{printf "%d", $2*1000}' ;; *) echo 99999 ;; esac
}
if [ "$MIRROR" = auto ]; then
  t_g=$(probe_ms https://registry.npmjs.org/ws); t_c=$(probe_ms https://registry.npmmirror.com/ws)
  if [ "$t_c" -lt "$t_g" ]; then MIRROR=cn; else MIRROR=global; fi
fi
if [ "$MIRROR" = cn ]; then
  NPM_REGISTRY=https://registry.npmmirror.com; NODE_DIST=https://npmmirror.com/mirrors/node
  PW_HOSTS="https://cdn.npmmirror.com/binaries/playwright https://playwright.download.prss.microsoft.com/dbazure/download/playwright"
else
  NPM_REGISTRY=https://registry.npmjs.org; NODE_DIST=https://nodejs.org/dist; PW_HOSTS=""
fi
say "下载源：$MIRROR（npm: $NPM_REGISTRY）"

# ---------- 显示 + VNC ----------
say "安装虚拟显示与 VNC…"
XVFB_BIN=""; X11VNC_BIN=""; XVNC_BIN=""
if [ "$PM" = apt ]; then pkg_try xvfb xauth x11-xkb-utils xfonts-base >/dev/null || true
else pkg_try xorg-x11-server-Xvfb xorg-x11-xauth xkbcomp xorg-x11-xkb-utils xorg-x11-fonts-misc >/dev/null || true; fi
XVFB_BIN=$(command -v Xvfb || true)
if [ "$BACKEND" != xvnc ]; then
  pkg_try x11vnc >/dev/null || true
  X11VNC_BIN=$(command -v x11vnc || true)
fi
if [ "$BACKEND" = xvnc ] || [ -z "$X11VNC_BIN" ] || [ -z "$XVFB_BIN" ]; then
  [ "$BACKEND" = xvfb ] && [ -z "$X11VNC_BIN" ] && die "x11vnc 装不上，可改用 --backend xvnc"
  if [ "$PM" = apt ]; then pkg_try tigervnc-standalone-server tigervnc-tools >/dev/null || true
  else pkg_try tigervnc-server tigervnc-server-minimal >/dev/null || true; fi
  XVNC_BIN=$(command -v Xvnc || true)
  [ -n "$XVNC_BIN" ] || die "Xvfb+x11vnc 与 TigerVNC Xvnc 都装不上，无法继续（请检查软件源）"
  BACKEND=xvnc
else
  BACKEND=xvfb
fi
say "显示方式：$BACKEND"
if [ "$WITH_WM" = 1 ]; then pkg_try openbox >/dev/null || warn "openbox 装不上，跳过窗口管理器"; fi

# ---------- 字体（中文/表情）----------
say "安装中文字体…"
if [ "$PM" = apt ]; then pkg_try fonts-noto-cjk fonts-noto-color-emoji fonts-wqy-zenhei >/dev/null || warn "中文字体没装上，网页中文可能显示为方块"
else pkg_try google-noto-sans-cjk-ttc-fonts google-noto-sans-cjk-fonts google-noto-sans-cjk-sc-fonts wqy-zenhei-fonts google-noto-emoji-color-fonts dejavu-sans-fonts >/dev/null || warn "中文字体没装上，网页中文可能显示为方块"; fi

# ---------- Node.js（≥20）----------
node_ok() { [ -x "$1" ] && "$1" -e 'process.exit(+process.versions.node.split(".")[0] >= 20 ? 0 : 1)' 2>/dev/null; }
NODE_BIN=""
for n in "$PREFIX/node/bin/node" "$(command -v node || true)" /usr/local/bin/node /usr/bin/node; do
  if [ -n "$n" ] && node_ok "$n" && [ -x "$(dirname "$n")/npm" ]; then NODE_BIN="$n"; break; fi
done
if [ -z "$NODE_BIN" ]; then
  say "下载 Node.js 22（$NODE_DIST）…"
  NV=$(curl -fsSL -m 30 "$NODE_DIST/index.json" | grep -o '"version":"v22\.[0-9.]*"' | head -1 | cut -d'"' -f4) || true
  [ -n "$NV" ] || NV=v22.12.0
  tmp=$(mktemp -d)
  curl -fL --retry 3 -m 600 -o "$tmp/node.tar.xz" "$NODE_DIST/$NV/node-$NV-linux-$NODE_ARCH.tar.xz" || die "Node.js 下载失败"
  rm -rf "$PREFIX/node"; mkdir -p "$PREFIX/node"
  tar -xJf "$tmp/node.tar.xz" -C "$PREFIX/node" --strip-components=1; rm -rf "$tmp"
  NODE_BIN="$PREFIX/node/bin/node"
  node_ok "$NODE_BIN" || die "Node.js 无法运行（glibc 太旧？CentOS 7 等不受支持）"
fi
NPM_BIN="$(dirname "$NODE_BIN")/npm"
export PATH="$(dirname "$NODE_BIN"):$PATH"
say "Node.js：$("$NODE_BIN" -v)（$NODE_BIN）"

# ---------- 程序文件 ----------
say "安装程序文件到 $PREFIX …"
SRC_DIR=/nonexistent
  [ -n "${BASH_SOURCE[0]:-}" ] && [ -f "${BASH_SOURCE[0]}" ] && SRC_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
mkdir -p "$PREFIX/app"
if [ -f "$SRC_DIR/files/server.js" ]; then
  cp -r "$SRC_DIR/files/." "$PREFIX/app/"
  cp "$SRC_DIR/uninstall.sh" "$PREFIX/uninstall.sh"
else
  # 单文件安装（含 curl | bash）：程序文件以 base64 tar.gz 内嵌在本脚本末尾
  [ -n "${DSH_PAYLOAD:-}" ] || die "安装包不完整：请下载完整 install.sh 后运行 sudo bash install.sh"
  printf '%s\n' "$DSH_PAYLOAD" | base64 -d | tar -xz -C "$PREFIX/app" || die "内嵌文件解包失败（下载被截断？）"
  mv "$PREFIX/app/uninstall.sh" "$PREFIX/uninstall.sh" 2>/dev/null || true
fi
rm -f "$PREFIX/app/uninstall.sh"
mkdir -p "$PREFIX/bin"; mv -f "$PREFIX/app/bin/"* "$PREFIX/bin/"; rmdir "$PREFIX/app/bin" 2>/dev/null || true
chmod 755 "$PREFIX/bin/"* "$PREFIX/uninstall.sh"
ln -sf "$PREFIX/bin/dsh-browser" "$LINK_DIR/dsh-browser"

say "安装 npm 依赖（noVNC、ws、Playwright MCP）…"
( cd "$PREFIX/app" && "$NPM_BIN" install --omit=dev --no-audit --no-fund --loglevel=error --registry "$NPM_REGISTRY" ) \
  || ( cd "$PREFIX/app" && "$NPM_BIN" install --omit=dev --no-audit --no-fund --loglevel=error --registry https://registry.npmjs.org ) \
  || die "npm 依赖安装失败"

# ---------- Chromium ----------
CHROMIUM_BIN=""
find_system_chromium() {
  local c real
  for c in chromium chromium-browser google-chrome-stable google-chrome; do
    real=$(command -v "$c" 2>/dev/null) || continue
    # Ubuntu 的 chromium-browser 是 snap 外壳，systemd 服务里不好用，跳过
    case "$real" in /snap/*) continue ;; esac
    [ "$(readlink -f "$real")" = /usr/bin/snap ] && continue
    if [ "$(wc -c < "$real")" -lt 8192 ] && grep -qs '/snap/' "$real"; then continue; fi
    echo "$real"; return 0
  done
  return 1
}
if [ "$CHROMIUM_MODE" != playwright ]; then
  CHROMIUM_BIN=$(find_system_chromium || true)
  if [ -z "$CHROMIUM_BIN" ]; then
    case "$PM" in
      apt) if [ "$OS_ID" != ubuntu ] && [[ " $OS_LIKE " != *" ubuntu "* ]]; then say "安装系统 Chromium…"; pkg_try chromium >/dev/null || true; fi ;;
      *)   say "安装系统 Chromium…"; pkg_try chromium >/dev/null || true ;;
    esac
    CHROMIUM_BIN=$(find_system_chromium || true)
  fi
  [ -z "$CHROMIUM_BIN" ] && [ "$CHROMIUM_MODE" = system ] && die "系统软件源没有可用的 Chromium，可改用 --chromium playwright"
fi
if [ -z "$CHROMIUM_BIN" ]; then
  say "用 Playwright 下载 Chromium（系统源没有可用的 Chromium 包）…"
  PWB="$PREFIX/ms-playwright"; mkdir -p "$PWB"
  PWCLI="$PREFIX/app/node_modules/playwright-core/cli.js"
  ok=0
  for host in $PW_HOSTS ""; do
    if PLAYWRIGHT_BROWSERS_PATH="$PWB" PLAYWRIGHT_DOWNLOAD_HOST="$host" "$NODE_BIN" "$PWCLI" install chromium --no-shell \
       || PLAYWRIGHT_BROWSERS_PATH="$PWB" PLAYWRIGHT_DOWNLOAD_HOST="$host" "$NODE_BIN" "$PWCLI" install chromium; then ok=1; break; fi
    warn "从 ${host:-默认源} 下载失败，换下一个…"
  done
  [ "$ok" = 1 ] || die "Chromium 下载失败"
  CHROMIUM_BIN=$(ls -d "$PWB"/chromium-*/chrome-linux*/chrome 2>/dev/null | sort -V | tail -1)
  [ -x "$CHROMIUM_BIN" ] || die "没找到下载的 Chromium"
  say "安装 Chromium 运行库…"
  if [ "$PM" = apt ]; then "$NODE_BIN" "$PWCLI" install-deps chromium >/dev/null 2>&1 || pkg_try libnss3 libatk1.0-0 libatk-bridge2.0-0 libcups2 libdrm2 libxkbcommon0 libxcomposite1 libxdamage1 libxfixes3 libxrandr2 libgbm1 libpango-1.0-0 libcairo2 libasound2 libasound2t64 libxshmfence1 >/dev/null || true
  else pkg_try nss nspr atk at-spi2-atk at-spi2-core cups-libs libdrm libxkbcommon libXcomposite libXdamage libXfixes libXrandr libXext libX11 libxcb mesa-libgbm pango cairo alsa-lib libxshmfence >/dev/null || true; fi
fi
"$CHROMIUM_BIN" --version >/dev/null 2>&1 || {
  missing=$(ldd "$CHROMIUM_BIN" 2>/dev/null | awk '/not found/{print $1}' | tr '\n' ' ')
  die "Chromium 无法运行：$CHROMIUM_BIN ${missing:+缺少库：$missing}"
}
say "Chromium：$("$CHROMIUM_BIN" --version 2>/dev/null | head -1)（$CHROMIUM_BIN）"

# ---------- 代理（可选）----------
PROXY_IMPL=node; TINYPROXY_BIN=""
if [ "$WITH_PROXY" = 1 ]; then
  pkg_try tinyproxy >/dev/null || true
  TINYPROXY_BIN=$(command -v tinyproxy || true)
  if [ -n "$TINYPROXY_BIN" ]; then
    PROXY_IMPL=tinyproxy
    # 系统自带的 tinyproxy 服务会占 8888，停掉，由 dsh-browser-proxy 以本机模式运行
    systemctl disable --now tinyproxy >/dev/null 2>&1 || true
  fi
  say "本机代理：$PROXY_IMPL 127.0.0.1:$PROXY_PORT"
fi

# ---------- 用户、目录、配置 ----------
if ! id "$SVC_USER" >/dev/null 2>&1; then
  NOLOGIN=$(command -v nologin || echo /sbin/nologin)
  useradd --system --home-dir "$STATE_DIR" --create-home --shell "$NOLOGIN" --user-group "$SVC_USER" 2>/dev/null \
    || useradd -r -d "$STATE_DIR" -m -s "$NOLOGIN" "$SVC_USER"
fi
mkdir -p "$STATE_DIR/profile" "$STATE_DIR/mcp-output" "$CONF_DIR"
chown -R "$SVC_USER:" "$STATE_DIR"; chmod 750 "$STATE_DIR"

XAUTH_FILE=""
if command -v xauth >/dev/null && command -v mcookie >/dev/null; then
  XAUTH_FILE="$STATE_DIR/.Xauthority"
  [ -s "$XAUTH_FILE" ] || { : > "$XAUTH_FILE"; xauth -f "$XAUTH_FILE" add ":99" . "$(mcookie)" >/dev/null 2>&1 || XAUTH_FILE=""; }
  [ -n "$XAUTH_FILE" ] && { chown "$SVC_USER:" "$XAUTH_FILE"; chmod 600 "$XAUTH_FILE"; }
fi

VNC_PASSWORD_FILE=""
if [ -n "$VNC_PW" ]; then
  if [ "$VNC_PW" = ask ]; then read -r -s -p "VNC 密码（6–8 位）: " VNC_PW </dev/tty; echo; fi
  VNC_PASSWORD_FILE="$CONF_DIR/vncpasswd"
  if [ -n "$X11VNC_BIN" ]; then "$X11VNC_BIN" -storepasswd "$VNC_PW" "$VNC_PASSWORD_FILE" >/dev/null 2>&1
  elif command -v vncpasswd >/dev/null; then printf '%s\n' "$VNC_PW" | vncpasswd -f > "$VNC_PASSWORD_FILE"
  else warn "没有生成 VNC 密码的工具，跳过密码"; VNC_PASSWORD_FILE=""; fi
  [ -n "$VNC_PASSWORD_FILE" ] && { chown "root:$SVC_USER" "$VNC_PASSWORD_FILE"; chmod 640 "$VNC_PASSWORD_FILE"; }
fi

if [ "$PROXY_IMPL" = tinyproxy ]; then
  cat > "$CONF_DIR/tinyproxy.conf" <<EOF
# DSH 服务器浏览器 · 仅本机 HTTP 代理（App「经 DSH 宿主」线路）
Port $PROXY_PORT
Listen 127.0.0.1
Timeout 600
MaxClients 100
Allow 127.0.0.1
Allow ::1
ConnectPort 443
ConnectPort 563
ConnectPort 80
DisableViaHeader Yes
LogLevel Warning
EOF
fi

PORT_PROXY=0; [ "$WITH_PROXY" = 1 ] && PORT_PROXY=$PROXY_PORT
cat > "$CONF_DIR/config.env" <<EOF
# DSH 服务器浏览器配置（改完执行 sudo dsh-browser restart）
VERSION=$VERSION
DISPLAY_NUM=99
RESOLUTION=$RESOLUTION
SCALE=$SCALE
DEPTH=24
DISPLAY_BACKEND=$BACKEND
XVFB_BIN=${XVFB_BIN:-Xvfb}
XVNC_BIN=${XVNC_BIN:-Xvnc}
X11VNC_BIN=${X11VNC_BIN:-x11vnc}
XAUTH_FILE=$XAUTH_FILE
CDP_PORT=9222
VNC_PORT=5900
WEB_PORT=6080
MCP_PORT=8931
PROXY_PORT=$PORT_PROXY
PROXY_IMPL=$PROXY_IMPL
TINYPROXY_BIN=$TINYPROXY_BIN
TINYPROXY_CONF=$CONF_DIR/tinyproxy.conf
VNC_PASSWORD_FILE=$VNC_PASSWORD_FILE
APP_DIR=$PREFIX/app
STATE_DIR=$STATE_DIR
PROFILE_DIR=$STATE_DIR/profile
NODE_BIN=$NODE_BIN
CHROMIUM_BIN=$CHROMIUM_BIN
CHROMIUM_SANDBOX=auto
CHROMIUM_KIOSK=0
CHROMIUM_PROXY=
CHROMIUM_EXTRA_FLAGS=
START_URL=$START_URL
BROWSER_LANG=$BROWSER_LANG
MCP_EXTRA_ARGS=
EOF
chmod 644 "$CONF_DIR/config.env"

# ---------- systemd ----------
say "写入 systemd 服务…"
unit() { # unit NAME DESC EXEC [AFTER] [EXTRA]
  cat > "$UNIT_DIR/$1.service" <<EOF
[Unit]
Description=$2
After=network.target ${4:-}
Wants=${4:-}
PartOf=dsh-browser.target

[Service]
Type=simple
User=$SVC_USER
Group=$SVC_USER
Environment=HOME=$STATE_DIR
Environment=DSH_BROWSER_CONFIG=$CONF_DIR/config.env
ExecStart=$PREFIX/bin/$3
Restart=always
RestartSec=2
${5:-}

[Install]
WantedBy=dsh-browser.target
EOF
}
cat > "$UNIT_DIR/dsh-browser.target" <<EOF
[Unit]
Description=DSH server browser (Xvfb + Chromium + VNC + noVNC + Playwright MCP)
Wants=network-online.target
After=network-online.target

[Install]
WantedBy=multi-user.target
EOF
unit dsh-browser-xvfb "DSH browser: virtual display :99 ($BACKEND)" run-display "" ""
unit dsh-browser-chromium "DSH browser: Chromium (CDP 127.0.0.1:9222)" run-chromium "dsh-browser-xvfb.service" "ExecStop=$PREFIX/bin/stop-chromium
KillMode=mixed
TimeoutStopSec=20"
unit dsh-browser-vnc "DSH browser: x11vnc (127.0.0.1:5900)" run-vnc "dsh-browser-xvfb.service" "NoNewPrivileges=yes"
unit dsh-browser-web "DSH browser: viewer + websockify (127.0.0.1:6080)" run-web "dsh-browser-vnc.service" "NoNewPrivileges=yes"
ENABLE=(dsh-browser-xvfb dsh-browser-chromium dsh-browser-web)
[ "$BACKEND" = xvfb ] && ENABLE+=(dsh-browser-vnc)
if [ "$WITH_MCP" = 1 ]; then
  unit dsh-browser-mcp "DSH browser: Playwright MCP over CDP (127.0.0.1:8931)" run-mcp "dsh-browser-chromium.service" "NoNewPrivileges=yes"
  ENABLE+=(dsh-browser-mcp)
fi
if [ "$WITH_PROXY" = 1 ]; then
  unit dsh-browser-proxy "DSH browser: local HTTP proxy (127.0.0.1:$PROXY_PORT)" run-proxy "" "NoNewPrivileges=yes"
  ENABLE+=(dsh-browser-proxy)
fi
systemctl daemon-reload
# 重装时先停旧的
systemctl stop dsh-browser-mcp dsh-browser-web dsh-browser-vnc dsh-browser-chromium dsh-browser-xvfb dsh-browser-proxy >/dev/null 2>&1 || true
[ "$BACKEND" = xvnc ] && systemctl disable dsh-browser-vnc >/dev/null 2>&1 || true
systemctl enable dsh-browser.target "${ENABLE[@]}" >/dev/null 2>&1
systemctl start dsh-browser.target
systemctl start "${ENABLE[@]}"

say "等待服务就绪…"
ok=0
for _ in $(seq 1 45); do
  if curl -fsS -m 3 --noproxy '*' http://127.0.0.1:6080/api/status 2>/dev/null | grep '"ok":true' >/dev/null; then ok=1; break; fi
  sleep 1
done
STATUS=$(curl -fsS -m 5 --noproxy '*' http://127.0.0.1:6080/api/status 2>/dev/null || echo '{}')

if [ -n "$REGISTER_DSH" ] && [ "$WITH_MCP" = 1 ]; then
  if [ "$REGISTER_DSH" = auto ]; then "$PREFIX/bin/dsh-browser" register-dsh || warn "没有自动写入 DSH 配置（见上面的说明）"
  else "$PREFIX/bin/dsh-browser" register-dsh "$REGISTER_DSH" || warn "没有写入 DSH 配置"; fi
fi

echo
if [ "$ok" = 1 ]; then echo "${c_b}${c_g}✓ DSH 服务器浏览器已安装并运行${c_0}"
else
  echo "${c_b}${c_y}! 已安装，但状态检查没通过，请看：sudo dsh-browser status / sudo dsh-browser logs chromium${c_0}"
fi
cat <<EOF
  分辨率   $RESOLUTION @${SCALE}x（$BACKEND）  浏览器资料 $STATE_DIR/profile
  CDP      http://127.0.0.1:9222      （只绑本机）
  查看页   http://127.0.0.1:6080/      （DSH 移动端 → 服务器浏览器）
  MCP      http://127.0.0.1:8931/mcp  （Playwright MCP，经 CDP 操作同一个浏览器）$( [ "$WITH_PROXY" = 1 ] && printf '\n  代理     127.0.0.1:%s            （App 内置浏览器 → 宿主代理端口填 %s）' "$PROXY_PORT" "$PROXY_PORT")

接下来：
  1. 手机 DSH 移动端（1.0.6+）→ 侧栏「服务器浏览器」，即可实时查看/点击/输入。
  2. 同一页点「把 Playwright MCP 加到 DSH」（或：sudo dsh-browser register-dsh 后重启 DSH）。
  3. 在 DSH 里对 agent 说：「用 browser 工具打开 https://example.com，告诉我页面标题」。
管理：dsh-browser status | logs | restart | open <网址> | password set | resolution 720x1560 1.4 | uninstall
EOF
[ "$ok" = 1 ] || echo "$STATUS"
exit 0
}

# ---- 内嵌程序文件（build.sh 生成，勿手改）----
read -r -d '' DSH_PAYLOAD <<'__DSH_PAYLOAD__' || true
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
+k//6T/9p//0n/7zf+f5Hwf4DwQAGAEA
__DSH_PAYLOAD__

main "$@"
