# 新手使用指南（从零到手机配对）

[English](beginner-guide.en.md)

DSH 移动端 = 手机 App + 你自己电脑/服务器上的 DeepSeek Harness（DSH）。
手机不直连大模型，而是加密连到你的 DSH：聊天、审批、文件、Git 都在你的机器上跑。
本文带你从零装好：**服务器部署 → 手机装 App → 配对 → 常见问题**。
文中地址、Key 都是占位符，换成你自己的；**配对码和 API Key 不要发给任何人、不要截图外传**。

## 你需要什么

| 东西 | 要求 |
|---|---|
| 一台常开的电脑/服务器 | Linux（Debian/Ubuntu 最省事）或 Windows 10/11；内存 ≥1GB 能跑核心功能 |
| Node.js | ≥ 22（一键脚本会自动装） |
| 手机 | Android 8.0+ |
| 模型渠道 | 任一 OpenAI 兼容渠道的 API Key（在 DSH 里配，不经过手机） |
| 网络 | 手机与服务器同 Wi-Fi 可局域网直连；异地用插件面板里的中转线路 |

## 第一步：部署服务器端

> **手机要连接，电脑上的 DSH 必须装 DSH 官方移动端插件 `dsh-mobile-plugin`**
> （作者 WNLUO，<https://github.com/WNLUO/dsh-mobile-plugin>）。没装它手机扫码也连不上。
> 下面的一键脚本会自动装好；已经装好 DSH 的看「方式 C」只补装插件。

### 方式 A：一键脚本（推荐新手）

> App 首次启动会显示 4 屏「新手引导」，里面的命令都带复制按钮；之后可在 设置 → 关于 →「新手引导」重看。

**Linux（Debian/Ubuntu）/ macOS**，以普通用户执行（不要 sudo 整脚本）。一行：

```bash
curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/scripts/install-linux.sh | bash
# jsDelivr 不通时：curl -fsSL https://raw.githubusercontent.com/qdmz/dsh-android-app/main/scripts/install-linux.sh | bash
```

或者先下载看一遍再跑（macOS 需已装 Homebrew 或 Node ≥ 22；systemd/扩展包仅 Linux）：

```bash
curl -fsSLO https://raw.githubusercontent.com/qdmz/dsh-android-app/main/scripts/install-linux.sh
bash install-linux.sh            # 可选：--port 3080 --systemd（常驻）--with-companion（扩展包）
```

脚本会：装 Node 22（如缺）→ `npm i -g @deepseek-ai/dsh` → 把 `dsh-mobile-plugin`
装进 `web` profile → 生成 `~/start-dsh-mobile.sh`。重复运行是安全的（幂等，不动已有配对）。
跑之前建议先打开脚本看一遍——这是好习惯，脚本不长。

**Windows**，普通 PowerShell（不需要管理员）。一行：

```powershell
irm https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/scripts/install-windows.ps1 -OutFile $env:TEMP\dsh-install.ps1; powershell -ExecutionPolicy Bypass -File $env:TEMP\dsh-install.ps1
```

或分两步：

```powershell
Invoke-WebRequest https://raw.githubusercontent.com/qdmz/dsh-android-app/main/scripts/install-windows.ps1 -OutFile install-windows.ps1
powershell -ExecutionPolicy Bypass -File .\install-windows.ps1
```

脚本会：经 winget 装 Node 22 LTS（如缺）→ 同上装 DSH 与插件 → 生成
`%USERPROFILE%\start-dsh-mobile.ps1`。

### 方式 B：手动（理解每一步）

```bash
npm i -g @deepseek-ai/dsh                          # DSH 本体，与插件同一代
dsh plugin --profile web add dsh-mobile-plugin     # 移动端插件装进 web profile
dsh web --no-open --port 3080 \
  --patch ~/.dsh/profiles/web/node_modules/dsh-mobile-plugin/cordis.patch.yml \
  --patch ~/.dsh/profiles/web/node_modules/dsh-mobile-plugin/cordis.mobile-host.yml
```

> ⚠️ 必须用 profile 方式（`dsh web …`）启动。无头 `node host.js` 启动没有 profile 上下文，
> 设置服务、插件管理器、热重载会被停用，App 里宿主设置/渠道/插件管理都用不了。

启动后浏览器打开 `http://127.0.0.1:3080` 能看到 DSH 界面即成功。
服务器常驻：Linux 用脚本的 `--systemd`（systemd --user 服务）或 tmux/screen；
Windows 把启动脚本快捷方式放进 `shell:startup` 或建任务计划。

### 方式 C：已经装好 DSH，只需装插件

```bash
dsh plugin --profile web add dsh-mobile-plugin     # 用别的 profile 就把 web 换成它的名字
dsh web                                            # 先停掉正在运行的 DSH，再以 profile 方式重启
```

插件登记为 profile 的 bundle，`dsh web`（即 `dsh --profile web`）启动时自动加载，无需额外参数；
桌面版也可以在 DSH「设置 → 插件」里搜索 `dsh-mobile-plugin` 安装。
无图形界面的服务器打开远程控制后，用下面的命令在终端打印配对二维码（插件装在 profile 里，
`dsh-mobile-plugin-pair` 默认不在 PATH，用完整路径）：

```bash
~/.dsh/profiles/web/node_modules/.bin/dsh-mobile-plugin-pair
```

### 配模型渠道

在 DSH 网页版里添加你的渠道（服务商地址 + 模型），API Key 写到服务器
`~/.dsh/.env`（Windows：`%USERPROFILE%\.dsh\.env`）后重启 DSH：

```ini
OFM_<渠道ID大写>_KEY=sk-你的key
```

### 可选扩展（按需再装）

- **Companion 扩展包**（仅 Linux）：凭据库、终端、Agent 管理/多 Agent 协作群。
  `curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh | sudo bash -s -- --agents`
  详见 [host-tools/companion](../host-tools/companion/README.md)。端口只绑 127.0.0.1，不要对公网开放。
- **服务器浏览器**（仅 Linux）：手机上看/操作服务器 Chromium。见 [host-tools/server-browser](../host-tools/server-browser/README.md)。
- **消息通道**（微信/QQ/飞书/钉钉/Telegram 进 DSH）：见 README「消息通道插件」一节。
- **快照与拉取插件 `dsh-mobile-devtools`**（工作区快照/回滚 + git pull/push，独立插件、与移动插件并存，移动插件升级不覆盖它）：插件暂未上 npm/公开 Release，先把 `dsh-mobile-devtools-0.3.3.tgz` 放进电脑持久目录 `~/.dsh/packages/`（别放临时目录，profile 重装时靠它重装），再装进 profile 并重启 DSH：
  `dsh plugin --profile web add ~/.dsh/packages/dsh-mobile-devtools-0.3.3.tgz`
  或重跑一键脚本带 `--with-devtools`（Windows：`-WithDevtools`）自动完成。装完确认 `~/.dsh/profiles/web/package.json` 的 `dsh.profile.bundles` 里有 `dsh-mobile-devtools`（只放进 `node_modules` 不登记不会装载）；重启后手机 App 扩展页下拉刷新，安装「快照与拉取」。自动快照在从手机发消息前打点（可在快照页关），手动快照永不自动删，回滚前自动打点。0.3.0 起同一插件还提供数据库只读、代码搜索、服务器浏览器控制台、Git 面板、项目/依赖/记忆/构建与 Gitee 接口，App 抽屉对应页面自动可用。Gitee 连接器在 App「连接器」页填私人令牌（Gitee 设置→安全设置→私人令牌，勾 user_info/projects/pull_requests/issues/notes），令牌只存服务器凭据库。

## 第二步：手机装 App

1. 到 [GitHub Releases](https://github.com/qdmz/dsh-android-app/releases/latest) 下载最新 APK。
2. 安装时允许「安装未知来源应用」。要求 Android 8.0+。
3. 之后升级可在 App「设置 → 检查更新」里完成（同签名可覆盖安装）。

### 想在电脑上用？装 DSH 桌面版（可选）

除了手机 App，还有 Windows / Linux 的 **DSH 桌面版**，功能与手机版基本一致，可以和手机同时使用（各自配对）。

<img src="screenshots/desktop-v0.2.0/dsh-desktop-linux-overview.png" width="720" alt="Linux 桌面版概览">

上图为 Linux 桌面版连接宿主后的概览页；更多界面截图见 [desktop/README.md](../desktop/README.md#运行截图linux)。

1. 打开 [desktop-v0.5.1 发布页](https://github.com/qdmz/dsh-android-app/releases/tag/desktop-v0.5.1)（注意：Releases 列表最上面标 Latest 的是安卓 APK，桌面版是标题为「DSH 桌面版」的那条）。
2. 按系统下载一个文件：
   - Windows 10/11：`DSH-Desktop-0.5.1-windows-x64.msi`，双击安装（不需要管理员；SmartScreen 提示时点「更多信息 → 仍要运行」）；
   - Ubuntu / Debian / 统信 UOS：`dsh-desktop_0.5.1_amd64.deb`，终端运行 `sudo apt install ./dsh-desktop_0.5.1_amd64.deb`；
   - Fedora / RHEL：`dsh-desktop-0.5.1.x86_64.rpm`，运行 `sudo dnf install ./dsh-desktop-0.5.1.x86_64.rpm`；
   - 不想安装：Windows 用 `-portable.zip`，Linux 用 `.AppImage` 或 `.tar.gz`。
3. Linux 上中文显示成方块：`sudo apt install fonts-noto-cjk` 后重开程序。
4. 卸载：Windows「设置 → 应用」；Linux `sudo apt remove dsh-desktop`（或 `sudo dnf remove dsh-desktop`）。配对数据在 `%APPDATA%\DSH-Desktop` 或 `~/.config/dsh-desktop`，卸载不删。
5. 配对方法见下一步：桌面版没有摄像头扫码，改为「粘贴邀请文本」「扫描屏幕上的二维码」或「从图片文件识别」（也可把二维码截图拖进窗口）。
6. 手机已经在用 Companion 扩展包（凭据库 / 终端等）时，桌面版也能同时用（扩展包需 1.0.11 及以上，重新运行安装命令即可升级）：在服务器上运行 `sudo dsh-companion add-device`（非 root 安装不加 sudo），10 分钟内把显示的设备码输入桌面版「需要配对」页；已经配好的另一台桌面版也可以在凭据页「扩展包设备」里生成设备码（安卓 App 没有这个入口）。
7. 桌面版查看凭据前要验证身份：Windows 上用 Windows Hello（指纹 / 人脸 / PIN）；没有 Windows Hello 或在 Linux 上，第一次会让你设一个「桌面版保护密码」（只存本机；忘了可以重置，但会删掉这台电脑上保存的凭据副本）。
8. 0.4.0 起扩展页、浏览器页在桌面版窗口里直接显示。第一次打开时会提示下载「内嵌浏览器」组件（约 150–165 MB，只下一次，解包后约占 460 MB 磁盘），点「下载并启用」即可；不想下载就点「用系统浏览器打开」，效果和以前一样。
9. 0.5.0 起弹出菜单、对话框不会再被网页区或终端盖住；浏览器页有书签和最近访问，终端可以调字号；关窗后托盘图标的提示里能看到运行中 / 待处理的任务数，右键托盘菜单可直接打开最近会话。桌面版和手机版有哪些不同、还差什么，见 [desktop/PARITY.md](../desktop/PARITY.md)。
10. 0.5.1 起：宿主没开语音识别时，点聊天页麦克风会提示下载「本机语音识别」组件（免费离线，首次约 25 MB 引擎 + 约 40 MB 中文或英文模型，只下一次；只支持 Windows x64 / Linux x64），之后说话就在这台电脑上转成文字，录音不上传；聊天页里可以直接 Ctrl+V 粘贴截图当图片发送，大图会自动压缩；Windows 上保存凭据的本机密钥改由系统 DPAPI 保护，升级后自动迁移，不用操作（要退回 0.5.0 时先设环境变量 `DSH_DPAPI=off` 运行一次 0.5.1）。

## 第三步：配对

1. 电脑浏览器打开 DSH →「移动端」插件面板 → 打开远程控制，
   配好**中转地址**或打开**局域网直连**，面板显示配对二维码。
   无图形界面的服务器：终端运行 `~/.dsh/profiles/web/node_modules/.bin/dsh-mobile-plugin-pair` 打印二维码与邀请文本。
2. 手机打开 App，配对页三选一：
   - **扫码配对**：对准电脑上的二维码；
   - **从相册导入配对码**：二维码截图已在手机相册时选图识别（v1.1.2+）；
   - **粘贴邀请文本**：复制 `dshpair://v1?data=…` 粘进输入框。
   - **桌面版**：粘贴邀请文本，或点「扫描屏幕上的二维码」（二维码就显示在这台电脑上时直接截屏识别），或「从图片文件识别」/把截图拖进窗口；
3. 配对成功自动进会话列表。**一张码只能用一次**，配好后电脑自动换票据；
   二维码/邀请文本等于钥匙，不要转发、不要发群里。
4. **一台电脑可以配对多部手机**：每部手机各扫一次配对码（码用过自动换新），在电脑端插件面板的设备列表里可单独解绑。
   多台服务器：App 里可再添加配对，左抽屉切换。换手机：新机重新配对即可（偏好可用「换机同步 → 扫码导入」迁移，配对与凭据不迁移）；
   注意 Companion 扩展包（终端/凭据/连接器）目前只认一台手机，换机后在服务器跑 `sudo dsh-companion reset-pairing` 再打开终端/凭据页认领。

连接方式：局域网/直连优先（同 Wi-Fi 最快），中转兜底；配对与每条请求都是
协议 v2 端到端加密，中转看不到内容。线路可在 App「设备与连接」里刷新/切换/探活。

## 常见问题

**App 里宿主设置/插件管理不可用，提示缺模块？**
DSH 不是 profile 方式启动的。按上面方式 B 的命令重启（或重跑一键脚本生成的启动脚本）。

**扫码没反应 / 识别不到？**
二维码载荷大时小屏难扫：放大电脑上的码、或改用「从相册导入」（先把码截图发到手机）、
或复制邀请文本粘贴。码过期/已用过就回面板刷新一张新的。

**配对成功但连不上 / 一直转圈？**
先确认服务器 DSH 还在跑（浏览器能打开 `http://127.0.0.1:3080`）；
同 Wi-Fi 检查路由器 AP 隔离；异地确认面板中转地址已配好；
App「设备与连接」里对每条线路点探活看哪条通。

**终端/凭据页提示没安装扩展包？**
那是 Companion（可选，Linux 专用）没装，按上面命令装；装过但换了手机，
先 `sudo dsh-companion reset-pairing` 再打开页面认领。

**卸载重装 App 后绑定的服务器没了？**
配对凭据在 App 私有存储里，卸载即清除。逐台重新配对即可，服务器侧数据不受影响；
覆盖升级（不卸载）不会丢。

**端口要开防火墙吗？**
核心功能不需要对公网开端口：局域网直连走内网，异地走中转。
不要把 DSH 端口（3080）或 Companion 端口（8932/8933/8934）直接暴露公网。

**升级服务器端？**
重跑一键脚本即可（升级本体、保留配对）；插件升级后重启 DSH。
App 与插件版本差太多时 App 会给出可复制的升级命令，照做即可。
