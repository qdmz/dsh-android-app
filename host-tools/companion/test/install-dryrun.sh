#!/bin/bash
# 安装器干跑（不需要 root、不需要真 systemd）：用 test/stub 下的 systemctl / loginctl / crontab 桩，
# .socket 由真实的 systemd-socket-activate 模拟。覆盖：
#   1. 非 root + systemd --user：写出 service/socket/看门狗单元，hub 经 socket 激活接管 fd，linger 开不了时写 cron 兜底；
#   2. 服务被停（socket 还在）→ 第一条连接自动拉起；dsh-companion up / doctor；
#   3. 重新运行安装器（升级）：保留模块、端口、手机配对（claimed）；
#   4. 无 systemd：后台进程 + cron；进程被杀 → watchdog / up 拉起；stop 后看门狗不再拉起。
# 用法：bash host-tools/companion/test/install-dryrun.sh   （systemd-socket-activate 不在 PATH 时可设 STUB_SA=路径）
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; INSTALL="$HERE/../install.sh"
SA="${STUB_SA:-$(command -v systemd-socket-activate || true)}"
[ -n "$SA" ] && [ -x "$SA" ] || { echo "SKIP: 没有 systemd-socket-activate（apt install systemd 或设 STUB_SA）"; exit 0; }
export STUB_SA="$SA"
W=$(mktemp -d); PIDS=()
cleanup() {
  for f in "$W"/*/state/*.pid "$W"/*/home/.local/state/dsh-companion/run/*.pid; do [ -f "$f" ] && kill "$(cat "$f")" 2>/dev/null; done
  rm -rf "$W"
}
trap cleanup EXIT
fail() { echo "FAIL: $*" >&2; exit 1; }
port() { python3 -c 'import socket;s=socket.socket();s.bind(("127.0.0.1",0));print(s.getsockname()[1])'; }
hz() { curl -fsS -m 10 --noproxy '*' "http://127.0.0.1:$1/healthz"; }

# ---------- 1. 非 root + systemd --user ----------
T="$W/u"; mkdir -p "$T/home" "$T/state"
HP=$(port); TP=$(port)
(
  export HOME="$T/home" STUB_STATE="$T/state" STUB_UNIT_DIR="$T/home/.config/systemd/user" PATH="$HERE/stub:$PATH" COMPANION_TEST=1
  bash "$INSTALL" --credentials --connectors --terminal --agents --port "$HP" --terminal-port "$TP" > "$T/install.log" 2>&1 || { cat "$T/install.log"; exit 1; }
)
U="$T/home/.config/systemd/user"
for f in dsh-companion.service dsh-companion.socket dsh-companion-terminal.service dsh-companion-terminal.socket dsh-companion-watchdog.service dsh-companion-watchdog.timer; do [ -f "$U/$f" ] || fail "缺单元 $f"; done
grep -q "ListenStream=127.0.0.1:$HP" "$U/dsh-companion.socket" || fail "socket 端口不对"
grep -q '^Restart=always' "$U/dsh-companion.service" || fail "缺 Restart=always"
grep -q 'COMPANION_SOCKETS=1' "$T/home/.config/dsh-companion/config.env" || fail "socket 激活没启用"
grep -q '# dsh-companion$' "$T/state/crontab" || fail "linger 开不了时应写 cron 兜底"
hz "$HP" | grep -q '"socketActivated":true' || fail "hub 没经 socket 激活接管 fd"
hz "$TP" | grep -q '"part":"terminal"' || fail "终端 /healthz 不对"
echo "ok 1 - 非 root systemd --user 安装：单元、socket 激活、cron 兜底"

# ---------- 2. 服务被停 → 第一条连接拉起；up / doctor ----------
(
  export HOME="$T/home" STUB_STATE="$T/state" STUB_UNIT_DIR="$U" PATH="$HERE/stub:$PATH"
  systemctl --user stop dsh-companion.service
  hz "$HP" | grep -q '"ok":true' || fail "服务停了以后第一条连接没把它拉起"
  D="$T/home/.local/share/dsh-companion/bin/dsh-companion"
  # 管理令牌：认领一次，升级后应仍是 claimed
  curl -fsS -m 10 -X POST -H 'content-type: application/json' -d '{"device":"dryrun"}' "http://127.0.0.1:$HP/api/claim" | grep -q token || fail "claim 失败"
  "$D" up --wait 10 > "$T/up.txt" || { cat "$T/up.txt"; fail "dsh-companion up"; }
  "$D" doctor > "$T/doctor.txt" || true
  grep -q "127.0.0.1:$HP 健康" "$T/doctor.txt" || { cat "$T/doctor.txt"; fail "doctor"; }
)
echo "ok 2 - 服务被停后自动拉起；up / doctor"

# ---------- 3. 重新运行安装器（升级）：保留模块、端口、配对 ----------
(
  export HOME="$T/home" STUB_STATE="$T/state" STUB_UNIT_DIR="$U" PATH="$HERE/stub:$PATH" COMPANION_TEST=1
  bash "$INSTALL" > "$T/install2.log" 2>&1 || { cat "$T/install2.log"; exit 1; }
)
curl -fsS -m 10 "http://127.0.0.1:$HP/api/status" | grep -q '"claimed":true' || fail "升级后手机配对丢了"
grep -q '^COMPANION_MODULES=credentials,connectors,agents$' "$T/home/.config/dsh-companion/config.env" || fail "升级后模块不对"
hz "$TP" >/dev/null || fail "升级后终端没起来"
echo "ok 3 - 重新运行安装器保留模块 / 端口 / 配对"

# ---------- 4. 无 systemd：后台进程 + cron + 看门狗 ----------
T="$W/n"; mkdir -p "$T/home" "$T/state" "$T/bin"
printf '#!/bin/sh\nexit 1\n' > "$T/bin/systemctl"; chmod +x "$T/bin/systemctl"; cp "$HERE/stub/crontab" "$HERE/stub/logger" "$T/bin/"
HP=$(port); TP=$(port)
(
  export HOME="$T/home" STUB_STATE="$T/state" PATH="$T/bin:$PATH"; unset COMPANION_TEST
  bash "$INSTALL" --credentials --terminal --port "$HP" --terminal-port "$TP" > "$T/install.log" 2>&1 || { cat "$T/install.log"; exit 1; }
  grep -q '# dsh-companion$' "$T/state/crontab" || fail "无 systemd 时应写 cron"
  D="$T/home/.local/share/dsh-companion/bin/dsh-companion"; R="$T/home/.local/state/dsh-companion/run"
  hz "$HP" >/dev/null || fail "后台进程没起来"
  kill "$(cat "$R/hub.pid")"; sleep 0.5
  "$D" watchdog --quiet >/dev/null; sleep 1.5
  hz "$HP" >/dev/null || fail "watchdog 没拉起被杀的 hub"
  kill "$(cat "$R/hub.pid")" "$(cat "$R/terminal.pid")"; sleep 0.5
  "$D" up --wait 10 >/dev/null || fail "up 没拉起"
  "$D" stop >/dev/null; "$D" watchdog --quiet >/dev/null; sleep 1
  ! hz "$HP" >/dev/null 2>&1 || fail "stop 之后看门狗不该再拉起"
)
echo "ok 4 - 无 systemd：后台进程 + cron；watchdog / up 拉起；stop 被尊重"
echo "install dry-run OK"
