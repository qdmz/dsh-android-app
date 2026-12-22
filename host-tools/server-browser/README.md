[English](README.en.md) | 简体中文

# DSH 服务器浏览器

在运行 DSH 宿主的 Linux 服务器上常驻一个**有界面的 Chromium**：

- 你在手机「DSH 移动端」（1.0.6+）的 **服务器浏览器** 页里实时看画面、点击、输入（登录网站、过验证码、扫码等）；
- DSH agent 通过 **Playwright MCP** 操作**同一个浏览器、同一套 cookie**——你登录过的网站，agent 直接就是登录状态。

所有端口**只绑 127.0.0.1**，不对外开放；手机经 DSH 移动端插件的加密预览管道访问，不需要开防火墙端口。

## 装了什么

| 组件 | 地址（仅本机） | systemd 服务 |
| --- | --- | --- |
| 虚拟显示 Xvfb `:99`（装不上 x11vnc 时改用 TigerVNC Xvnc） | — | `dsh-browser-xvfb` |
| 有界面 Chromium，固定资料目录 `/var/lib/dsh-browser/profile`，CDP | `127.0.0.1:9222` | `dsh-browser-chromium` |
| x11vnc（可共享） | `127.0.0.1:5900` | `dsh-browser-vnc` |
| 查看页（noVNC）+ WebSocket⇄VNC + 状态/输入 API（`/api/status` 等） | `127.0.0.1:6080` | `dsh-browser-web` |
| Playwright MCP（Streamable HTTP，经 CDP 连上面那个 Chromium） | `http://127.0.0.1:8931/mcp` | `dsh-browser-mcp` |
| 可选：本机 HTTP 代理（tinyproxy，装不上用内置 node 代理） | `127.0.0.1:8888` | `dsh-browser-proxy` |

全部挂在 `dsh-browser.target` 下，开机自启、崩溃自动重启。程序在 `/opt/dsh-browser`，配置在 `/etc/dsh-browser/config.env`，浏览器资料（cookie/登录）在 `/var/lib/dsh-browser`，以专用系统用户 `dsh-browser` 运行。

自动拉起（1.0.7+）：查看页 6080 有 `dsh-browser-web.socket`（systemd socket 激活），服务被停 / 崩溃 / 没起来时，App 第一条连接就会把查看页连同显示、VNC、Chromium 一起拉起；各服务 `Restart=always`。旧版本重新运行安装命令即可升级。

支持 Debian / Ubuntu / CentOS / Rocky / Alma / openEuler / 华为云 EulerOS，x86_64 与 arm64，需要 systemd。脚本自动识别 apt / dnf / yum，系统源没有 Chromium 时用 Playwright 下载；npm / Node / Playwright 下载源自动测速（国内走 npmmirror）。约需 3–10 分钟。

## 一行安装

在宿主服务器上（root 或 sudo）：

```bash
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/server-browser/install.sh | sudo bash
```

jsDelivr 不通时用 GitHub 备用地址：

```bash
curl -fsSL https://raw.githubusercontent.com/qdmz/dsh-android-app/main/host-tools/server-browser/install.sh | sudo bash
```

同时装「经 DSH 宿主」上网用的本机代理（App 内置浏览器的宿主代理端口填 8888）：

```bash
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/server-browser/install.sh | sudo bash -s -- --with-proxy
```

`install.sh` 是单文件（程序文件内嵌），也可以下载后 `sudo bash install.sh [选项]`。重复运行即为升级/重装，保留浏览器资料。

常用选项：

| 选项 | 说明 |
| --- | --- |
| `--with-proxy [--proxy-port 8888]` | 同时装仅本机 HTTP 代理 |
| `--preset phone\|phone-hd\|tablet\|desktop` | 分辨率预设（默认 phone = 720x1560 @1.4，网页约 514px 宽，接近手机布局） |
| `--resolution WxH --scale S` | 自定义分辨率与缩放 |
| `--chromium auto\|system\|playwright` | 浏览器来源 |
| `--backend auto\|xvfb\|xvnc` | 显示方式 |
| `--vnc-password ask\|<密码>` | 给 VNC 设密码（默认不设，本来就只接受本机连接） |
| `--register-dsh[=路径/cordis.patch.yml]` | 安装后把 MCP 服务器写进 DSH profile |
| `--mirror auto\|cn\|global` | 下载源 |
| `--start-url URL` `--lang zh-CN` `--no-mcp` `--with-wm` | 起始页、浏览器语言、不装 MCP、装 openbox |

## 管理命令

```bash
dsh-browser status                      # 各服务与端口状态
sudo dsh-browser start|stop|restart     # 启停全部服务
sudo dsh-browser logs [chromium|vnc|xvfb|web|mcp|proxy] [-f]
dsh-browser open https://example.com    # 让服务器浏览器打开网址
sudo dsh-browser password set|clear     # 设置 / 清除 VNC 密码
sudo dsh-browser resolution 720x1560 1.4
dsh-browser mcp                         # 显示给 DSH / 其它客户端用的 MCP 配置
sudo dsh-browser register-dsh [路径]     # 写进 DSH profile（之后重启 DSH）
sudo dsh-browser unregister-dsh [路径]
sudo dsh-browser uninstall [--purge]
```

## 让 DSH agent 使用

二选一：

1. **App 一键（推荐）**：手机「服务器浏览器」页 → **把 Playwright MCP 加到 DSH**。它写入宿主 `mcp-manager` 设置的 `servers.browser`（Streamable HTTP，`http://127.0.0.1:8931/mcp`），即时生效，无需重启。需要宿主以 profile 方式运行（`dsh web …`，MCP 管理器已加载）。
2. **命令行**：`sudo dsh-browser register-dsh`，把一段 `mcp-server-browser`（serverName `browser`）写进 `~/.dsh/profiles/web/cordis.patch.yml`（自动备份原文件），然后重启 DSH。

新建会话后 agent 会多出 `mcp__browser__*` 工具（打开网页、点击、输入、截图、读取页面结构等）。agent 的工具调用可能需要你在聊天里批准。

示例提示词：

- 「用服务器浏览器（browser 工具）打开 https://news.ycombinator.com ，把前 10 条标题和链接整理成表格。」
- 「用 browser 工具在 https://example.com 注册账号（用户名 xxx，邮箱 xxx）。遇到验证码或短信验证时停下来告诉我，我在手机『服务器浏览器』里处理完会说『继续』。」
- 「我已经在服务器浏览器里登录了 xxx 网站。用 browser 工具打开订单页，把最近 20 条订单导出成 CSV 保存到工作区。」

其它 MCP 客户端可用：`{"mcpServers":{"browser":{"url":"http://127.0.0.1:8931/mcp"}}}`，或 stdio 方式 `/opt/dsh-browser/bin/mcp-stdio`。

## 安全说明

- CDP 9222、VNC 5900、查看页 6080、MCP 8931、代理 8888 **全部只绑 127.0.0.1**；Xvfb `-nolisten tcp`。不要用防火墙/反代把它们暴露到公网：CDP 与 MCP 等于浏览器的完全控制权。
- 手机端访问走 dsh-mobile-plugin 的加密预览管道（与 App 内置浏览器打开电脑端口相同），只有已配对的设备能用。
- 浏览器资料里有你登录过的网站的 cookie，属于敏感数据；同一台服务器上能访问 127.0.0.1 的程序（包括 DSH agent）都能操作这个浏览器。
- 本机代理只监听 127.0.0.1（tinyproxy 另外只放行 127.0.0.1 / ::1，CONNECT 只允许 443/563/80 端口）。注意：本机任何程序都能经它访问宿主所在内网。
- 可选 VNC 密码只是多一道保护；主要的边界是「只绑本机 + 加密管道」。

## 卸载

```bash
sudo dsh-browser uninstall            # 停止并删除服务与程序，保留浏览器资料与配置
sudo dsh-browser uninstall --purge    # 连同 /var/lib/dsh-browser、/etc/dsh-browser 与 dsh-browser 用户一起删除
```

卸载会先移除 `register-dsh` 写进 DSH profile 的段落；App 一键写入的 `mcp-manager` 设置可在 App「MCP 服务器」里删除。系统软件包（Xvfb、x11vnc、Chromium、字体、tinyproxy）不会卸载。

## 开发

改了 `files/` 或 `uninstall.sh` 后运行 `bash build.sh` 重新内嵌到 `install.sh`；`bash verify-payload.sh` 检查内嵌内容一致与语法（CI 也会跑）。
