#!/bin/bash
# DSH 服务器浏览器 —— 卸载
#   sudo bash uninstall.sh            停止并删除服务与程序，保留浏览器资料（cookie/登录）与配置
#   sudo bash uninstall.sh --purge    连同 /var/lib/dsh-browser、/etc/dsh-browser 与 dsh-browser 用户一起删除
# 系统软件包（Xvfb、x11vnc、Chromium、字体、tinyproxy）不会卸载，需要时用 apt/dnf 自行删除。
set -u
PURGE=0
for a in "$@"; do case "$a" in --purge) PURGE=1 ;; -y|--yes) ;; *) echo "unknown option: $a" >&2; exit 1 ;; esac; done
[ "$(id -u)" = 0 ] || { echo "请用 root 运行 / run as root" >&2; exit 1; }

SERVICES="dsh-browser-mcp dsh-browser-web dsh-browser-vnc dsh-browser-chromium dsh-browser-xvfb dsh-browser-proxy"
# 先把写进 DSH profile 的 MCP 段落去掉（如果写过）
[ -x /opt/dsh-browser/bin/dsh-browser ] && /opt/dsh-browser/bin/dsh-browser unregister-dsh 2>/dev/null || true

systemctl disable --now dsh-browser.target >/dev/null 2>&1 || true
systemctl disable --now dsh-browser-web.socket >/dev/null 2>&1 || true; rm -f /etc/systemd/system/dsh-browser-web.socket
for s in $SERVICES; do systemctl disable --now "$s" >/dev/null 2>&1 || true; rm -f "/etc/systemd/system/$s.service"; done
rm -f /etc/systemd/system/dsh-browser.target
systemctl daemon-reload
systemctl reset-failed >/dev/null 2>&1 || true

rm -f /usr/local/bin/dsh-browser
rm -rf /opt/dsh-browser
echo "已删除服务与程序（/opt/dsh-browser）。"

if [ "$PURGE" = 1 ]; then
  rm -rf /var/lib/dsh-browser /etc/dsh-browser
  userdel dsh-browser >/dev/null 2>&1 || true
  groupdel dsh-browser >/dev/null 2>&1 || true
  echo "已删除浏览器资料、配置与 dsh-browser 用户。"
else
  echo "保留了浏览器资料 /var/lib/dsh-browser 与配置 /etc/dsh-browser（彻底删除：sudo bash uninstall.sh --purge）。"
fi
