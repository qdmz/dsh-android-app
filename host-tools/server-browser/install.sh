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

VERSION=1.0.7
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
# 查看页（6080）走 socket 激活（1.0.7）：服务被停/崩溃/没起来时，App 第一条连接就会把它连同显示、VNC、Chromium 一起拉起
WEB_DEPS="dsh-browser-vnc.service dsh-browser-chromium.service"; [ "$BACKEND" = xvnc ] && WEB_DEPS="dsh-browser-xvfb.service dsh-browser-chromium.service"
unit dsh-browser-web "DSH browser: viewer + websockify (127.0.0.1:6080)" run-web "$WEB_DEPS dsh-browser-web.socket" "NoNewPrivileges=yes"
cat > "$UNIT_DIR/dsh-browser-web.socket" <<EOF
[Unit]
Description=DSH browser: viewer socket (127.0.0.1:6080, socket activation)
PartOf=dsh-browser.target

[Socket]
ListenStream=127.0.0.1:6080
FileDescriptorName=web
NoDelay=true

[Install]
WantedBy=sockets.target dsh-browser.target
EOF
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
# socket 激活：先停旧的 web 服务让出 6080，再起 socket；起不来（极老的 systemd / 端口被占）就退回普通服务
if systemctl enable dsh-browser-web.socket >/dev/null 2>&1 && systemctl start dsh-browser-web.socket; then :
else
  warn "dsh-browser-web.socket 没能启动，查看页改为普通服务（不影响使用，只是停掉后不会被第一条连接自动拉起）"
  systemctl disable dsh-browser-web.socket >/dev/null 2>&1 || true; rm -f "$UNIT_DIR/dsh-browser-web.socket"; systemctl daemon-reload
fi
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
__DSH_PAYLOAD__

main "$@"
