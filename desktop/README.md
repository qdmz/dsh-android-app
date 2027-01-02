# DSH 桌面版（Windows / Linux）

在电脑上使用的 DSH 客户端：与运行 [DeepSeek Harness（DSH）](https://github.com/WNLUO/dsh-mobile-plugin) 的宿主电脑加密配对，聊天、审批、管理插件 / 模型渠道 / 宿主设置 / 定时任务 / 工作区与 Git 等，功能与 [安卓版](../README.md) 对齐。
宿主可以是另一台电脑或服务器，也可以就是这台电脑。

- 技术：Kotlin + Compose Multiplatform for Desktop（JVM），安装包内置 Java 运行时，不需要另装 Java。
- 协议层直接复用仓库里的 `core/`（E2EE、配对、信封、SSE、分块下载、v3 分片上传）；界面直接编译 `app/` 里与平台无关的源码，安卓专有的部分由本目录提供桌面实现。
- 版本独立于安卓版，tag 为 `desktop-vX.Y.Z`；更新记录见 [CHANGELOG.md](CHANGELOG.md)。

## 运行截图（Linux）

以下为桌面版 0.2.0 在 Ubuntu（XFCE）上连接宿主后的实际界面：

| 概览 | 会话 |
| --- | --- |
| <img src="../docs/screenshots/desktop-v0.2.0/dsh-desktop-linux-overview.png" width="640" alt="Linux 桌面版概览"> | <img src="../docs/screenshots/desktop-v0.2.0/dsh-desktop-linux-sessions.png" width="640" alt="Linux 桌面版会话"> |
| **协作群** | **工作区与文件** |
| <img src="../docs/screenshots/desktop-v0.2.0/dsh-desktop-linux-groups.png" width="640" alt="Linux 桌面版协作群"> | <img src="../docs/screenshots/desktop-v0.2.0/dsh-desktop-linux-workspace.png" width="640" alt="Linux 桌面版工作区与文件"> |
| **连接器** | **终端** |
| <img src="../docs/screenshots/desktop-v0.2.0/dsh-desktop-linux-connectors.png" width="640" alt="Linux 桌面版连接器"> | <img src="../docs/screenshots/desktop-v0.2.0/dsh-desktop-linux-terminal.png" width="640" alt="Linux 桌面版终端"> |
| **App 设置** | |
| <img src="../docs/screenshots/desktop-v0.2.0/dsh-desktop-linux-settings.png" width="640" alt="Linux 桌面版 App 设置"> | |

## 下载哪个文件

到 [Releases](https://github.com/qdmz/dsh-android-app/releases) 找标题为「DSH 桌面版」的条目（tag `desktop-v…`；注意页面最上面标着 Latest 的是安卓版）。

| 系统 | 推荐 | 其它 |
| --- | --- | --- |
| Windows 10 / 11（x64） | `DSH-Desktop-<版本>-windows-x64.msi` | `…-windows-x64-setup.exe`（安装程序）、`…-windows-x64-portable.zip`（免安装，解压运行 `DSH-Desktop.exe`） |
| Ubuntu / Debian / 深度 / 统信 UOS 等（x64） | `dsh-desktop_<版本>_amd64.deb` | `…-x86_64.AppImage`、`…-linux-x64.tar.gz`（免安装） |
| Fedora / RHEL / openSUSE 等（x64） | `dsh-desktop-<版本>.x86_64.rpm` | 同上 |

每个 Release 都附 `SHA256SUMS.txt`，可核对下载文件：

```bash
sha256sum -c SHA256SUMS.txt --ignore-missing        # Linux
```
```powershell
Get-FileHash .\DSH-Desktop-0.5.1-windows-x64.msi -Algorithm SHA256   # Windows，与 SHA256SUMS.txt 对照
```

## 安装与卸载

### Windows

- **安装**：双击 `.msi`（或 `-setup.exe`），按提示选择目录。默认按当前用户安装，不需要管理员权限；完成后开始菜单「DSH → DSH-Desktop」与桌面都有快捷方式。
  安装包暂未做代码签名，SmartScreen 可能提示「已保护你的电脑」：点「更多信息 → 仍要运行」。
- **升级**：直接运行新版 `.msi`，会覆盖旧版并保留配对与设置；也可在程序里「App 设置 → 检查更新」下载并启动安装程序。
- **卸载**：「设置 → 应用 → 已安装的应用」里找到 DSH-Desktop 卸载。配对、凭据与设置保存在 `%APPDATA%\DSH-Desktop`，卸载不会删除；要彻底清除请手动删除这个文件夹。
- **免安装版**：解压 zip，运行 `DSH-Desktop\DSH-Desktop.exe`；删除文件夹即卸载（数据目录同上）。

### Linux

```bash
# Debian / Ubuntu 系
sudo apt install ./dsh-desktop_0.2.0_amd64.deb
# Fedora / RHEL 系
sudo dnf install ./dsh-desktop-0.2.0.x86_64.rpm
```

安装到 `/opt/dsh-desktop`，应用菜单「开发」分类里出现 DSH-Desktop，也可在终端运行 `/opt/dsh-desktop/bin/DSH-Desktop`。

- **卸载**：`sudo apt remove dsh-desktop`（或 `sudo dnf remove dsh-desktop`）。数据在 `~/.config/dsh-desktop`，要彻底清除请手动删除。
- **AppImage**：`chmod +x DSH-Desktop-*.AppImage && ./DSH-Desktop-*.AppImage`（较新的发行版若提示缺 FUSE，装 `libfuse2` 或用 `--appimage-extract-and-run` 运行）。
- **免安装 tar.gz**：`tar -xzf DSH-Desktop-*-linux-x64.tar.gz && ./DSH-Desktop/bin/DSH-Desktop`。
- **中文显示成方块**：系统缺中文字体，装一个即可，例如 `sudo apt install fonts-noto-cjk`（或 `fonts-wqy-microhei`）。
- 托盘图标与通知依赖桌面环境的系统托盘（GNOME 需要 AppIndicator 扩展）；没有托盘时通知改为窗口内提示。程序只运行一个实例：已在后台（托盘）时再从菜单启动会直接把原窗口调出来。

## 首次配对

1. 宿主电脑上：浏览器打开 DSH →「移动端」插件面板 → 打开远程控制，配好**中转地址**或**局域网直连**，面板显示配对二维码。
   无图形界面的服务器：终端运行 `~/.dsh/profiles/web/node_modules/.bin/dsh-mobile-plugin-pair` 打印二维码与 `dshpair://` 邀请文本。
   还没装 DSH？按 [新手使用指南](../docs/beginner-guide.md) 第一步部署。
2. 打开 DSH 桌面版，首次会先选语言、看新手引导，然后在配对页任选一种：
   - **粘贴邀请文本**：复制 `dshpair://v1?data=…` 粘进输入框，点「用邀请文本配对」；
   - **扫描屏幕上的二维码**：配对二维码显示在这台电脑（或接在这台电脑上的另一块屏）上时，点它会截屏识别；
   - **从图片文件识别配对码**：选一张配对二维码截图；也可以把截图直接拖进窗口。
3. 配对成功进入概览。**一张码只能用一次**，配好后宿主自动换新码；配对码等于钥匙，不要转发。
4. 可配对多台宿主，在概览右上角或「设备与连接」里切换。

连接方式：局域网 / 直连优先，中转兜底；配对与之后每条请求都走协议 v2 端到端加密（AES-256-GCM + HMAC），中转看不到内容。

## 与安卓版的差异

逐功能对照（已对齐 / 平台替代 / 缺失 / 未验证）见 [PARITY.md](PARITY.md)。下表只列主要差异。

| 安卓 | 桌面版 |
| --- | --- |
| 扫码配对（摄像头） | 截屏识别屏幕上的二维码 / 图片文件识别 / 粘贴邀请文本 / 拖入图片 |
| 内置浏览器（WebView） | 「浏览器（端口映射）」：把宿主端口经加密通道映射到本机 `localhost`，0.4.0 起在窗口内嵌 Chromium（JCEF）里打开（系统浏览器为备用），0.5.0 起有书签 / 历史 / 最近访问；公网可即时切换经 DSH 宿主 / 本机直连；DSH 网页版一键打开 |
| 服务器浏览器页内嵌 | 画面直接在窗口里：内置 VNC（RFB）客户端经映射的查看页 `/websockify` 连接，鼠标 / 滚轮 / 键盘直接操作，地址栏、前进后退刷新、「输入文字」（支持中文）、复制选中文字、VNC 密码（0.3.0 起；系统浏览器为备用） |
| 终端页内嵌 | 窗口内 JediTerm 终端，多标签页、断线重连回放、可调字号（0.5.0）（0.3.0 起；系统浏览器为备用；桌面有完整键盘，不需要快捷键条） |
| 扩展页（WebView + bridge） | 本机 127.0.0.1 为每个扩展起独立端口的小服务，0.4.0 起在窗口内嵌 Chromium（JCEF）里显示（只能停在本扩展的源内，外链交给系统浏览器；系统浏览器为备用），bridge 白名单与路径校验同安卓，另支持 `close` / `embedded` |
| 指纹 / 锁屏验证（凭据页） | Windows Hello（Windows，经 PowerShell 调系统验证）或「桌面版保护密码」（0.3.0 起，见下文「查看凭据前的验证」） |
| Keystore 加密存储 | 用户目录下 AES-256-GCM 加密文件。主密钥：Linux 为 `secure.key`（0600）；Windows 0.5.1 起由 DPAPI（当前用户）保护为 `secure.key.dpapi`，旧 `secure.key` 自动迁移，设 `DSH_DPAPI=off` 启动一次可还原（降级到 0.5.0 前用） |
| 系统通知 / 前台保活服务 | 托盘通知；「App 设置 → 后台保持连接」打开后关窗留在托盘 |
| 桌面小组件（Widget） | 托盘图标提示：宿主、连接状态、运行中 / 待处理数；托盘菜单列出最近会话（待处理 / 运行中优先），点开直接进对话（0.5.0 起） |
| 分享到 App | 把文件 / 文字拖进窗口：发到新对话或上传到工作区；聊天页里 Ctrl+V 粘贴截图 / 图片 / 文件（0.5.1） |
| 聊天图片压缩 | 与安卓同一套上限（≤1.5 MB 原样，否则长边 ≤2048、JPEG 85），另转正 EXIF 方向、透明 PNG 保留透明（0.5.1） |
| 语音输入（手机或宿主识别） | 宿主识别；宿主没有识别服务或识别失败时回退到本机离线识别 Vosk（0.5.1，见下文「本机语音识别」） |
| 本地文件（手机沙盒 + 授权目录） | 直接浏览本机目录：主目录、桌面 / 文档 / 下载、磁盘根，加上自己添加的常用目录（0.2.0 起） |
| 本地代码（在手机目录里搜） | 在本机目录里全文搜索、预览、编辑、上传到宿主（0.2.0 起） |
| 划词「发送到 DSH」（系统选字菜单） | 「划词入口」页读剪贴板：发到新对话 / 存收藏；或把选中的文字拖进窗口（0.2.0 起） |
| 检查更新（APK） | 只读 `desktop-v*` Release，按系统下载 .msi / .deb / .rpm / 便携包，SHA-256 取自 GitHub API |

**不适用、已略过**：系统选字菜单里的「发送到 DSH」（Android ProcessText，用「划词入口」页代替）、屏幕方向设置、壁纸取色。

## 内嵌浏览器（扩展页 / 浏览器页）

0.4.0 起扩展页与「浏览器（端口映射）」页默认直接在窗口里显示，使用 [JCEF](https://github.com/chromiumembedded/java-cef)（Chromium Embedded Framework 的 Java 绑定，经 [jcefmaven](https://github.com/jcefmaven/jcefmaven) 146.0.10 = Chromium 146）。

- **组件按需下载**：安装包里只有 JCEF 的 Java 部分。第一次打开内嵌页时出现「内嵌浏览器」卡片，点「下载并启用」才下载本平台的 Chromium 组件（Windows x64 约 162 MB、Linux x64 约 148 MB），依次尝试阿里云 / 华为云 / 腾讯云 Maven 镜像、Maven Central、GitHub，可断点续传；文件大小与 SHA-256 固定在程序里，不一致就丢弃。解包后连同浏览数据约占 **460 MB** 磁盘，位于数据目录的 `jcef/` 与 `jcef-profile/`，删掉这两个文件夹即可清理（下次使用重新下载）。
- **离线电脑**：事先下载好对应平台的 `jcef-natives-<平台>-<tag>.jar`（Maven Central `me.friwi` 组），设置环境变量 `DSH_JCEF_JAR=该文件路径` 后启动，同样做 SHA-256 校验。
- **不想用内嵌**：卡片上勾选「扩展页与浏览器页总是用系统浏览器打开」，或直接点「用系统浏览器打开」。不支持的平台（Windows ARM、32 位系统）自动退回系统浏览器。
- **上网线路**：内嵌浏览器经本机路由代理（只绑 127.0.0.1）访问网络。浏览器页「公网经 DSH 宿主」打开时，公网请求经加密通道转给宿主的 HTTP 代理；关闭时本机直连，并沿用系统代理设置。切换即时生效；映射到本机的端口、扩展页都不经代理。
- **弹窗与网页区**：网页区是原生组件。0.5.0 起弹出菜单、下拉框、对话框用独立的顶层窗口绘制，不再被网页区（和终端）盖住；如在个别桌面环境（例如某些 Wayland 合成器）上弹窗位置或焦点异常，可设环境变量 `DSH_LAYERS=COMPONENT` 回到旧的同画布绘制（此时弹窗可能被网页区盖住）。
- 许可：JCEF 与 CEF 为 BSD 许可，jcefmaven 为 Apache-2.0；Chromium 及其第三方组件的许可随组件包（CEF 发行包）一起提供。

## 本机语音识别（0.5.1）

宿主（DSH）没有语音识别服务时，点聊天页麦克风会弹出「本机语音识别」对话框：选中文或英文，点「下载」。

- 用 [Vosk](https://alphacephei.com/vosk/)（Apache-2.0，离线、免费）。引擎取自 Maven 上的 `com.alphacephei:vosk:0.3.45`（约 25 MB，依次尝试阿里云 / 华为云 / 腾讯云 Maven 镜像、Maven Central），只解出本平台的原生库；模型为 `vosk-model-small-cn-0.22`（约 42 MB）或 `vosk-model-small-en-us-0.15`（约 39 MB），依次尝试 hf-mirror、alphacephei.com、Hugging Face。大小与 SHA-256 固定在程序里，支持断点续传。
- 下载后识别完全在本机进行，录音不上传，边说边显示半句，单次最长 60 秒；宿主识别失败时也会用同一段录音在本机再识别一次。
- 组件在数据目录 `vosk/` 下（解包后约 150 MB 以内），对话框里可一键删除。
- 只支持 Windows x64 与 Linux x64；其它系统 / 架构会提示改用宿主识别。开发或离线环境可设 `DSH_VOSK_LIB` 指向自备的 libvosk。

## 内置终端

0.3.0 起终端页直接在窗口里：宿主上的扩展包（Companion）终端模块经 DSH 加密通道映射到本机，桌面版用 WebSocket 连接，不开 SSH 端口。

- 右上角「+」开新终端，标签页切换；标签上的「×」关闭并结束该会话。
- 窗口缩放时终端尺寸同步到宿主；网络断开后点「重新连接」会接回原会话并回放之前的输出。同一会话在别处（另一个窗口或浏览器）打开时，这里提示「在别处打开了」。
- 扩展包没有终端模块时页面给出安装命令（服务器上重新运行安装命令加 `--terminal`，登录用户用 `--terminal-user` 指定）。
- 工具条上「在系统浏览器打开」保留为备用。

终端组件使用 [JediTerm](https://github.com/JetBrains/jediterm) 3.53（JetBrains）。JediTerm 以 LGPL-3.0 与 Apache-2.0 双许可发布，许可证原文见其仓库的 [LICENSE-LGPLv3.txt](https://github.com/JetBrains/jediterm/blob/master/LICENSE-LGPLv3.txt)。桌面版按 LGPL-3.0 使用：以未修改的独立 jar（`jediterm-core`、`jediterm-ui`，来自 Maven Central）动态链接，位于安装目录的应用库目录（Linux `lib/app`，Windows `app`），可自行替换为兼容版本；JediTerm 源码见上述仓库。

## 查看凭据前的验证

0.3.0 起，凭据页查看 / 复制凭据等敏感操作前要先验证身份（取代之前的确认框）：

- **Windows**：优先 Windows Hello（指纹 / 人脸 / PIN）。系统弹出「Windows 安全」窗口，可能在本窗口后面。
- **没有 Windows Hello 或在 Linux 上**：第一次使用时设置「桌面版保护密码」（至少 4 位）。密码只存在这台电脑上，以 PBKDF2-SHA256 加盐哈希保存在加密文件 `prefs/dsh_auth.enc` 里，不上传。
- 连续输错 5 次锁定 30 秒。
- **忘记密码**：验证框里点「忘记密码？」→「重置并删除本机凭据」。会清除保护密码，并删除这台电脑上保存的凭据（「只存本机」/「两者并存」的本机副本）；服务器扩展包里的凭据不受影响。之后重新设置密码即可。

## 扩展包多设备（Companion 1.0.11+）

扩展包（凭据库、终端、Agent 管理等）最早只认第一台认领它的设备：手机认领后，桌面版只能清除配对。Companion 1.0.11 起可以加设备，手机和桌面版同时使用：

1. 升级扩展包：在服务器上重新运行扩展包安装命令（见 [host-tools/companion](../host-tools/companion/README.md)），保留模块、端口、凭据库与已配对设备。
2. 生成一次性设备码，任选一种：
   - 服务器上运行 `sudo dsh-companion add-device`（非 root / 插件形态安装不加 sudo）；
   - 在已经配好的另一台桌面版上：凭据页「扩展包设备」卡片 →「添加设备（生成设备码）」。
3. 10 分钟内，在新桌面版的「需要配对」页输入设备码。

设备码只存哈希、用一次即作废；连续输错 10 次锁定 10 分钟。「扩展包设备」卡片可以查看已配对的设备并移除某台设备；服务器上 `dsh-companion reset-pairing` 仍会清除全部设备。安卓 App 不显示这些入口，首台设备的认领方式不变。

## 数据位置

| 系统 | 目录 |
| --- | --- |
| Windows | `%APPDATA%\DSH-Desktop` |
| Linux | `$XDG_CONFIG_HOME/dsh-desktop`（默认 `~/.config/dsh-desktop`） |

`prefs/dsh_secure.enc`（设备身份与宿主凭据）、`prefs/dsh_vault.enc`（凭据安全卡）、`prefs/dsh_auth.enc`（桌面版保护密码的哈希）为加密文件；保存到「下载」的文件在 `~/Downloads/DSH`。
环境变量 `DSH_DESKTOP_HOME` 可改数据目录（便携 / 多账户测试）。

## 从源码构建

需要 JDK 17。

```bash
./gradlew -p desktop run                 # 直接运行
./gradlew -p desktop test :core:test     # 单元测试
./gradlew -p desktop packageDeb packageRpm createDistributable   # Linux 安装包 / 便携目录
./gradlew -p desktop packageMsi packageExe                       # Windows（需在 Windows 上）
```

产物在 `desktop/build/compose/binaries/main/`。打包后的程序支持自检：`DSH-Desktop --self-test 结果.txt`（协议向量、加密存储、二维码、扩展页服务、本地文件读写、离屏渲染），CI 每次都跑。

### 代码结构

- `desktop/build.gradle.kts`：独立 Gradle 构建（不在安卓根工程里，安卓 CI 不受影响），`include(":core")` 指向 `../core`，并把 `../app/src/main/java` 作为源码目录编译——排除列表里的文件由桌面版自己实现。
- `src/main/kotlin/desk/compat/`：最小安卓 API 兼容层（`Context`、`SharedPreferences`、`Uri`、`Intent`、`Toast`、`LocalContext`、`BackHandler`、文件选择器等），让共享界面源码不改一行就能在桌面编译；语义按桌面重新解释（例如 `startActivity(ACTION_VIEW)` = 系统浏览器打开）。
- `src/main/kotlin/desk/app/`：替换安卓专有页面与组件的桌面实现（根界面、配对、浏览器、终端、扩展页宿主、更新、通知、收藏库等）。
- 安卓 `app/` 新增页面时，若用到兼容层没有的安卓 API，桌面 CI（`.github/workflows/desktop.yml`）会编译失败：给兼容层补上，或把该文件加进排除列表并在 `desk/app/` 提供桌面实现。

## 发布流程

推 tag `desktop-vX.Y.Z`（`desktop/build.gradle.kts` 默认版本号与 `CHANGELOG.md` 先更新）→ Desktop CI 在 windows-latest / ubuntu-latest 构建、自检 → 自动建 Release（附件 + `SHA256SUMS.txt` + `desktop-latest.json`，正文取 CHANGELOG 本版一段），标为非 Latest，不影响安卓 App 的自更新。发布后把 `desktop-latest.json` 同步到 `desktop/latest.json`（桌面版检查更新的镜像回退清单）。
