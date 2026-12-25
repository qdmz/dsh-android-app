#!/usr/bin/env bash
# DSH 移动端 · Linux / macOS 一键部署
# 一行：curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/scripts/install-linux.sh | bash
#      （带参数：… | bash -s -- --systemd --port 3080）
# 装：Node.js 22（如缺）→ DeepSeek Harness (@deepseek-ai/dsh) → dsh-mobile-plugin
#     → 生成启动脚本（可选 systemd --user 服务 / Companion 扩展包 / 快照插件 devtools）
# 幂等：重复运行只补缺、升级，不删已有配对与会话（都在 ~/.dsh）。
# 用法：bash install-linux.sh [--profile web] [--port 3080] [--systemd] [--with-companion] [--with-devtools]
set -euo pipefail

PROFILE="web"
PORT="3080"
WITH_SYSTEMD=0
WITH_COMPANION=0
WITH_DEVTOOLS=0
while [ $# -gt 0 ]; do
  case "$1" in
    --profile) PROFILE="${2:?--profile 需要值}"; shift 2 ;;
    --port) PORT="${2:?--port 需要值}"; shift 2 ;;
    --systemd) WITH_SYSTEMD=1; shift ;;
    --with-companion) WITH_COMPANION=1; shift ;;
    --with-devtools) WITH_DEVTOOLS=1; shift ;;
    -h|--help) grep '^#' "$0" | head -8; exit 0 ;;
    *) echo "未知参数：$1（--help 看用法）" >&2; exit 2 ;;
  esac
done

say()  { printf '\n==> %s\n' "$*"; }
warn() { printf '!! %s\n' "$*" >&2; }
die()  { printf '失败：%s\n' "$*" >&2; exit 1; }

OS="$(uname -s)"
case "$OS" in
  Linux|Darwin) ;;
  *) die "这是 Linux / macOS 脚本；Windows 请用 install-windows.ps1" ;;
esac
if [ "$(id -u)" = "0" ]; then
  warn "你正以 root 运行：DSH 的配对/会话会落在 /root/.dsh。长期使用建议用普通用户跑本脚本。"
fi

# ---------- 1. Node.js >= 22 ----------
node_major() { command -v node >/dev/null 2>&1 && node -p 'process.versions.node.split(".")[0]' 2>/dev/null || echo 0; }
if [ "$(node_major)" -ge 22 ]; then
  say "Node.js 已满足：$(node -v)"
else
  say "安装 Node.js 22（当前：$(node -v 2>/dev/null || echo 未安装)）"
  if [ "$OS" = "Darwin" ]; then
    command -v brew >/dev/null 2>&1 || die "macOS 请先装 Homebrew（https://brew.sh）或从 https://nodejs.org 装 Node.js >= 22，再重跑本脚本"
    brew install node@22 || die "brew install node@22 失败"
    PATH="$(brew --prefix node@22)/bin:$PATH"; export PATH
    warn "node@22 是 keg-only：长期使用请把 $(brew --prefix node@22)/bin 加进 PATH（brew info node@22 有说明）"
  elif command -v apt-get >/dev/null 2>&1; then
    # Debian/Ubuntu：NodeSource 官方源
    SUDO=""; [ "$(id -u)" != "0" ] && SUDO="sudo"
    curl -fsSL https://deb.nodesource.com/setup_22.x | $SUDO -E bash - \
      || die "NodeSource 源配置失败，检查网络后重试，或手动装 Node 22：https://nodejs.org"
    $SUDO apt-get install -y nodejs || die "apt 安装 nodejs 失败"
  else
    die "非 Debian/Ubuntu 系请先手动安装 Node.js >= 22（https://nodejs.org），再重跑本脚本"
  fi
  [ "$(node_major)" -ge 22 ] || die "Node 安装后版本仍 < 22：$(node -v 2>/dev/null || echo 无)"
fi
command -v npm >/dev/null 2>&1 || die "找不到 npm，请重装 Node.js（官方包自带 npm）"

# ---------- 2. DSH 本体 + 移动插件 ----------
say "安装/升级 DeepSeek Harness（@deepseek-ai/dsh）"
npm i -g @deepseek-ai/dsh || die "npm i -g @deepseek-ai/dsh 失败（权限问题可配 npm prefix 到家目录，勿乱用 sudo）"
command -v dsh >/dev/null 2>&1 || die "dsh 命令不在 PATH，检查 npm 全局 bin 是否在 PATH：$(npm prefix -g)/bin"

PLUGIN_DIR="$HOME/.dsh/profiles/$PROFILE/node_modules/dsh-mobile-plugin"
if [ -d "$PLUGIN_DIR" ]; then
  say "dsh-mobile-plugin 已在 profile「$PROFILE」，跳过安装（如需升级：dsh plugin --profile $PROFILE add dsh-mobile-plugin）"
else
  say "把 dsh-mobile-plugin 装进 profile「$PROFILE」"
  dsh plugin --profile "$PROFILE" add dsh-mobile-plugin \
    || die "插件安装失败；确认 dsh 版本与插件同代，网络能访问 npm registry"
fi
[ -f "$PLUGIN_DIR/cordis.patch.yml" ] || warn "没找到 $PLUGIN_DIR/cordis.patch.yml，启动命令里的 patch 路径可能要按实际调整"

# ---------- 3. 启动脚本 ----------
START_SH="$HOME/start-dsh-mobile.sh"
say "生成启动脚本 $START_SH"
cat > "$START_SH" <<EOF
#!/usr/bin/env bash
# DSH（profile=$PROFILE，端口 $PORT）+ 移动插件。profile 方式启动才有
# 设置服务/插件管理器/热重载；不要改成无头 node host.js。
exec dsh web --no-open --port $PORT \\
  --patch "$PLUGIN_DIR/cordis.patch.yml" \\
  --patch "$PLUGIN_DIR/cordis.mobile-host.yml"
EOF
chmod +x "$START_SH"

# ---------- 4. 可选：systemd --user 常驻 ----------
if [ "$WITH_SYSTEMD" = "1" ] && [ "$OS" = "Darwin" ]; then
  warn "macOS 没有 systemd，跳过常驻服务；可用 tmux/screen，或自建 launchd plist 指向 $START_SH"
elif [ "$WITH_SYSTEMD" = "1" ]; then
  if command -v systemctl >/dev/null 2>&1; then
    say "安装 systemd --user 服务 dsh-mobile.service"
    UNIT_DIR="$HOME/.config/systemd/user"; mkdir -p "$UNIT_DIR"
    cat > "$UNIT_DIR/dsh-mobile.service" <<EOF
[Unit]
Description=DeepSeek Harness (mobile profile)
After=network-online.target

[Service]
ExecStart=$START_SH
Restart=on-failure
RestartSec=5

[Install]
WantedBy=default.target
EOF
    systemctl --user daemon-reload
    systemctl --user enable --now dsh-mobile.service \
      || warn "服务启动失败，看日志：journalctl --user -u dsh-mobile -n 50"
    warn "服务器重启后要自动拉起，还需管理员执行一次：sudo loginctl enable-linger $USER"
  else
    warn "没有 systemctl，跳过常驻服务；用 nohup $START_SH & 或 tmux/screen 保活"
  fi
fi

# ---------- 5. 可选：Companion 扩展包（凭据/终端/Agent 群，Linux 专用） ----------
if [ "$WITH_COMPANION" = "1" ] && [ "$OS" = "Darwin" ]; then
  warn "Companion 扩展包是 Linux 服务器服务，macOS 跳过（不影响核心配对聊天）"
elif [ "$WITH_COMPANION" = "1" ]; then
  say "安装 Companion 扩展包（会以 sudo 运行官方 install.sh，先自己看一眼脚本更稳妥）"
  curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh \
    | sudo bash -s -- --agents \
    || warn "Companion 安装失败不影响核心配对，可稍后按 host-tools/companion/README.md 手动装"
fi

# ---------- 6. 可选：快照/拉取插件 dsh-mobile-devtools（独立插件，与移动插件并存） ----------
# 暂未上 npm / 公开 Release：tgz 先放持久目录 ~/.dsh/packages/（别放 /tmp，
# profile 重装时靠它重装），本脚本从那里取最新一份装进 profile 并核对 bundles 登记。
if [ "$WITH_DEVTOOLS" = "1" ]; then
  DEVTOOLS_TGZ="$(ls -t "$HOME"/.dsh/packages/dsh-mobile-devtools-*.tgz 2>/dev/null | head -1 || true)"
  if [ -z "$DEVTOOLS_TGZ" ]; then
    warn "没找到 ~/.dsh/packages/dsh-mobile-devtools-*.tgz：先把插件包放进该目录再重跑本脚本（带 --with-devtools）。核心配对不受影响。"
  else
    say "把 dsh-mobile-devtools（$DEVTOOLS_TGZ）装进 profile「$PROFILE」"
    if dsh plugin --profile "$PROFILE" add "$DEVTOOLS_TGZ"; then
      # 只把包放进 node_modules 不登记 bundles，插件不会被装载——核对登记结果。
      if node -e 'const p=require(process.argv[1]);process.exit((p.dsh?.profile?.bundles||[]).includes("dsh-mobile-devtools")?0:1)' \
           "$HOME/.dsh/profiles/$PROFILE/package.json" 2>/dev/null; then
        say "dsh-mobile-devtools 已登记进 profile「$PROFILE」的 bundles，重启 DSH 后手机扩展页刷新即可安装「快照与拉取」"
      else
        warn "dsh-mobile-devtools 未出现在 ~/.dsh/profiles/$PROFILE/package.json 的 dsh.profile.bundles 里，插件不会被装载；请在插件管理里确认登记后重启 DSH"
      fi
    else
      warn "dsh-mobile-devtools 安装失败不影响核心配对，可稍后手动装：dsh plugin --profile $PROFILE add $DEVTOOLS_TGZ"
    fi
  fi
fi

# ---------- 完成 ----------
cat <<EOF

==> 部署完成。下一步：
1. 启动 DSH：  $START_SH
   （已装 systemd 服务则它已在运行：systemctl --user status dsh-mobile）
2. 浏览器打开 http://127.0.0.1:$PORT ，在「移动端」插件面板打开远程控制，
   配好中转地址或局域网直连，面板会显示配对二维码。
   无图形界面的服务器：终端运行 $HOME/.dsh/profiles/$PROFILE/node_modules/.bin/dsh-mobile-plugin-pair
   打印二维码与邀请文本（插件装在 profile 里，短命令默认不在 PATH）。
3. 手机装「DSH 移动端」App（GitHub Releases），扫码配对；
   二维码截图在相册里时，App 配对页点「从相册导入配对码」；
   也可复制 dshpair:// 邀请文本粘贴配对。一张码只能用一次。
4. 模型渠道 API Key 写在 ~/.dsh/.env（如 OFM_<渠道ID大写>_KEY=...），改完重启 DSH。
   Key 不要发到聊天/截图里。
5. 可选快照/拉取插件 dsh-mobile-devtools：tgz 放 ~/.dsh/packages/ 后重跑本脚本
   带 --with-devtools（或手动 dsh plugin --profile $PROFILE add <tgz>），重启 DSH 后
   手机扩展页刷新安装「快照与拉取」。
EOF
