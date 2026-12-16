# DSH 服务器浏览器 · 运行脚本公用部分（被 run-* 引用）
# 配置默认在 /etc/dsh-browser/config.env，可用 DSH_BROWSER_CONFIG 指到别处（测试用）。
CONF="${DSH_BROWSER_CONFIG:-/etc/dsh-browser/config.env}"
if [ -r "$CONF" ]; then set -a; . "$CONF"; set +a; fi
: "${DISPLAY_NUM:=99}" "${RESOLUTION:=720x1560}" "${SCALE:=1.4}" "${DEPTH:=24}"
: "${CDP_PORT:=9222}" "${VNC_PORT:=5900}" "${WEB_PORT:=6080}" "${MCP_PORT:=8931}" "${PROXY_PORT:=0}"
: "${APP_DIR:=/opt/dsh-browser/app}" "${STATE_DIR:=/var/lib/dsh-browser}" "${PROFILE_DIR:=$STATE_DIR/profile}"
: "${NODE_BIN:=node}" "${DISPLAY_BACKEND:=xvfb}" "${XVFB_BIN:=Xvfb}" "${XVNC_BIN:=Xvnc}" "${X11VNC_BIN:=x11vnc}"
export DISPLAY=":$DISPLAY_NUM"
[ -n "${XAUTH_FILE:-}" ] && [ -r "$XAUTH_FILE" ] && export XAUTHORITY="$XAUTH_FILE"
export NO_PROXY="127.0.0.1,localhost,::1${NO_PROXY:+,$NO_PROXY}" no_proxy="127.0.0.1,localhost,::1${no_proxy:+,$no_proxy}"
SCREEN_W="${RESOLUTION%x*}"; SCREEN_H="${RESOLUTION#*x}"

log() { echo "[dsh-browser] $*" >&2; }

# 等 X 显示起来（Xvfb/Xvnc 重启时，Chromium 与 x11vnc 会先退出再由 systemd 拉起，这里等它就绪）
wait_display() {
  i=0
  while [ ! -S "/tmp/.X11-unix/X$DISPLAY_NUM" ]; do
    i=$((i + 1)); [ "$i" -gt 60 ] && { log "display $DISPLAY not ready after 30s"; return 1; }
    sleep 0.5
  done
}

port_up() { (exec 3<>"/dev/tcp/127.0.0.1/$1") 2>/dev/null; }
