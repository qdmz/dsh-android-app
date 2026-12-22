#!/bin/bash
# 卸载 DSH Mobile Companion（--purge 同时删除凭据库与配置；服务器浏览器另用 dsh-browser uninstall）
set -u
PURGE=0; [ "${1:-}" = --purge ] && PURGE=1
PREFIX="$(cd "$(dirname "$(readlink -f "$0")")" && pwd)"
if [ "$(id -u)" = 0 ] && [ -f /etc/dsh-companion/config.env ]; then CONF_DIR=/etc/dsh-companion; SC=systemctl; UNIT_DIR=/etc/systemd/system; LINK=/usr/local/bin/dsh-companion
else CONF_DIR="${COMPANION_CONF_DIR:-$HOME/.config/dsh-companion}"; SC="systemctl --user"; UNIT_DIR="$HOME/.config/systemd/user"; LINK="$HOME/.local/bin/dsh-companion"; fi
set -a; . "$CONF_DIR/config.env" 2>/dev/null; set +a
$SC disable --now dsh-companion-watchdog.timer >/dev/null 2>&1 || true; rm -f "$UNIT_DIR/dsh-companion-watchdog.timer" "$UNIT_DIR/dsh-companion-watchdog.service"
for u in dsh-companion dsh-companion-terminal dsh-companion-agents; do
  $SC disable --now "$u.socket" >/dev/null 2>&1 || true; rm -f "$UNIT_DIR/$u.socket"
  $SC disable --now "$u.service" >/dev/null 2>&1 || true; rm -f "$UNIT_DIR/$u.service"
done
# cron 兜底（非 root / 无 systemd 安装时写的）
command -v crontab >/dev/null && crontab -l 2>/dev/null | grep -q '# dsh-companion$' && { crontab -l 2>/dev/null | grep -v '# dsh-companion$' | crontab - 2>/dev/null || true; }
$SC daemon-reload >/dev/null 2>&1 || true
for f in "${COMPANION_DATA_DIR:-/nonexistent}"/run/*.pid; do [ -f "$f" ] && kill "$(cat "$f")" 2>/dev/null; done
"$PREFIX/bin/dsh-companion" unregister-dsh >/dev/null 2>&1 || true
rm -f "$LINK"
if [ "$PURGE" = 1 ]; then rm -rf "${COMPANION_DATA_DIR:-/nonexistent}" "$CONF_DIR"; [ "$(id -u)" = 0 ] && userdel dsh-companion 2>/dev/null; echo "已删除凭据库与配置"; else echo "保留了凭据库 ${COMPANION_DATA_DIR:-} 与配置 $CONF_DIR（彻底删除用 --purge）"; fi
rm -rf "$PREFIX"
echo "DSH Mobile Companion 已卸载"
