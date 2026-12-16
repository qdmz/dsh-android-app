## DSH 移动端 v1.0.6（versionCode: 11）

**新功能：服务器浏览器**
- 在 DSH 宿主所在的 Linux 服务器上常驻一个有界面的 Chromium（Xvfb :99 + x11vnc + noVNC 查看页 + Playwright MCP），手机侧栏 / 概览 / 浏览器菜单进入「服务器浏览器」，经加密预览管道实时查看、点击、滑动。
- 查看页为手机优化：后退 / 前进 / 刷新 / 地址栏 / 标签页切换；文字输入框经 CDP 直接输入（支持中文输入法），常用按键（回车、退格、Tab、Esc、方向、翻页），粘贴手机剪贴板、复制网页选中文字。
- 状态卡：显示、VNC、Chromium（CDP）、标签页与当前页、Playwright MCP、本机代理是否在线；未安装 / 部分服务未运行 / 通道未建立分别给出说明、管理命令与复制诊断。
- 一键「把 Playwright MCP 加到 DSH」：写入宿主 mcp-manager 设置 servers.browser（Streamable HTTP，http://127.0.0.1:8931/mcp），即时生效；agent 新会话里就有 mcp__browser__* 工具，与你操作同一个浏览器、同一套 cookie。附示例提示词（点即复制）。
- 服务器端一行安装（Debian/Ubuntu/CentOS/Rocky/Alma/openEuler/EulerOS，x86_64/arm64，systemd 开机自启，全部端口只绑 127.0.0.1）：
  `curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/server-browser/install.sh | sudo bash`
  （GitHub 备用：`https://raw.githubusercontent.com/qdmz/dsh-android-app/main/host-tools/server-browser/install.sh`；加 `-s -- --with-proxy` 同时装内置浏览器「经 DSH 宿主」线路用的本机代理 127.0.0.1:8888）。管理命令 `dsh-browser`，说明见 host-tools/server-browser/README.md。

**验证情况**
- 沙箱（arm64 Debian）里跑通 Xvfb + x11vnc + Chromium + 查看页 + Playwright MCP，对局域网测试宿主（未连中转）经预览管道打开查看页、读状态、一键加 MCP 并由 agent 调用 mcp__browser__browser_navigate 成功；安装脚本做过 curl | bash 的桩环境干跑（apt/systemctl 为桩）。真实服务器上的完整安装、手机真机与中转线路上的表现尚未验证。

用同一签名证书，可直接覆盖安装 1.0.x（App 内「检查更新」即可升级）。AI 生成的内容均带「AI 生成」标识。

---

## DSH Mobile v1.0.6 (versionCode: 11)

**New: Server browser**
- A headed Chromium kept running on the Linux server that hosts DSH (Xvfb :99 + x11vnc + noVNC viewer + Playwright MCP). Open "Server browser" from the drawer, the overview or the browser menu to watch, tap and scroll it live through the encrypted preview channel.
- Phone-friendly viewer: back / forward / reload / address bar / tab switcher; a text box that types straight into the page over CDP (works with Chinese IMEs), common keys (Enter, Backspace, Tab, Esc, arrows, Page Down), paste from the phone clipboard and copy the page selection.
- Status card: display, VNC, Chromium (CDP), tabs and current page, Playwright MCP and the local proxy; "not installed", "some services down" and "channel failed" each come with an explanation, management commands and Copy diagnostics.
- One tap "Add Playwright MCP to DSH": writes servers.browser into the host's mcp-manager settings (Streamable HTTP, http://127.0.0.1:8931/mcp) and applies immediately; new agent sessions get mcp__browser__* tools on the same browser and cookies you use. Example prompts included (tap to copy).
- One-line server install (Debian/Ubuntu/CentOS/Rocky/Alma/openEuler/EulerOS, x86_64/arm64, systemd autostart, every port bound to 127.0.0.1):
  `curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/server-browser/install.sh | sudo bash`
  (GitHub fallback: `https://raw.githubusercontent.com/qdmz/dsh-android-app/main/host-tools/server-browser/install.sh`; add `-s -- --with-proxy` for the local proxy 127.0.0.1:8888 used by the in-app browser's "Via DSH host" route). Manage with `dsh-browser`; see host-tools/server-browser/README.en.md.

**Verification**
- In the sandbox (arm64 Debian): Xvfb + x11vnc + Chromium + viewer + Playwright MCP running; against a LAN-only test host (no relay) the viewer opened through the preview channel, status was read, the one-tap MCP add worked and the agent called mcp__browser__browser_navigate successfully; the installer was dry-run as curl | bash with stubbed apt/systemctl. A full install on a real server, real phones and the relay route are not yet verified.

Signed with the same certificate, so it installs over any 1.0.x ("Check for updates" in the app upgrades it). AI-generated content is labelled "AI generated".

---

## DSH 移动端 v1.0.5（versionCode: 10）

**内置浏览器：点了没反应 / 页面空白时不再无声无息**
- 每次点击立即有反馈：进度条 + 状态文字（「正在向电脑查询网页版地址…」「正在建立加密预览通道…」「正在加载…」）。
- 查询网页版（/host-web）与建立预览通道各有 15 秒上限：先试握一条管道，建不起来就给错误卡，而不是一直转圈或白屏。错误卡写明可能是中转线路不支持预览通道的 WebSocket 升级，并给出电脑侧 / 中转 nginx 的配置（`proxy_http_version 1.1`、`Upgrade` / `Connection` 头、较长的 `proxy_read_timeout`）。
- 空白检测：页面加载完约 3 秒后检查内容；主文档打开了但什么都没渲染出来时，顶部显示警告条（含第一条错误、复制诊断、重试）。经电脑的页面有资源经通道失败（网络错误 / 管道失败 / 5xx）时也会提示。
- 工具栏常驻「复制诊断」：无论是否出错都能复制，内容含版本、WebView 版本、当前线路与连接地址、/host-web 返回（不含令牌）、代理统计与试握耗时、子资源失败、HTTP 错误、console 错误、操作步骤时间线。

**内置浏览器：变成一个真正能用的浏览器**
- 地址栏可输入任意地址：纯数字 = 电脑端口；localhost / 127.0.0.1 / 私网 IP / .local 等（可带端口与路径）= 经加密通道走电脑；其它网址（不写协议自动补 https://）= 在内置浏览器里打开。地址栏显示当前网址，可编辑。
- 公网网址两条线路，地址栏左侧图标切换并标明当前页面走哪条：**手机直连**，或 **经 DSH 宿主**（经加密通道借用宿主机器本机的 HTTP 代理上网，如 Clash 7890 / tinyproxy 8888；在浏览器菜单或「App 设置 → 内置浏览器」填端口）。localhost / 私网地址始终走电脑。
- 后退 / 前进 / 刷新 / 停止加载 / 主页（起始页）/ 书签按钮；「⋮」菜单：复制当前链接、分享、在系统浏览器打开、书签（添加 / 列表 / 删除）、历史记录（可清空）、页内查找、电脑版网站（UA 切换）、线路与宿主代理端口、复制诊断。
- 页面里的外链不再踢到系统浏览器，直接在内置浏览器里按当前线路打开；指向电脑其它端口 / 私网地址的链接自动换一条预览通道。

**验证情况**
- 沙箱里对局域网测试宿主（DSH 0.2.3-alpha.3 / dsh-mobile-plugin 0.5.188，未连中转）验证：DSH 网页版经预览通道完整渲染（无头 Chromium）、电脑上无服务端口的失败页、「经 DSH 宿主」线路（HTTPS 经 CONNECT、HTTP/2，Chromium 与 OkHttp 均通过）。手机真机与中转线路上的表现尚未验证。

用同一签名证书，可直接覆盖安装 1.0.x（1.0.4 内「检查更新」即可升级）。AI 生成的内容均带「AI 生成」标识。

---

## DSH Mobile v1.0.5 (versionCode: 10)

**Browser: no more silent taps or blank pages**
- Every tap gives immediate feedback: a progress bar plus a status line ("Asking the computer for the web UI address…", "Opening encrypted preview channel…", "Loading…").
- Looking up the web UI (/host-web) and opening the preview channel are each capped at 15 seconds: the app first test-opens one pipe and shows an error card if it can't, instead of spinning forever or going blank. The card explains that the relay route may not support the preview channel's WebSocket upgrade and lists the nginx settings needed (`proxy_http_version 1.1`, `Upgrade` / `Connection` headers, a long `proxy_read_timeout`).
- Blank-page detection: about 3 seconds after a page finishes, the app checks whether anything rendered; if the document loaded but nothing rendered, a warning bar shows the first error with Copy diagnostics and Retry. Computer-side pages also warn when resources fail through the channel (network errors / pipe failures / 5xx).
- "Copy diagnostics" is always on the toolbar, error or not: versions, WebView version, current route and connection address, the /host-web reply (token removed), proxy counters and probe time, subresource failures, HTTP errors, console errors and a timeline of steps.

**Browser: a real browser now**
- The address bar takes any address: digits = a port on the computer; localhost / 127.0.0.1 / private IPs / .local etc. (with port and path) = through the encrypted channel to the computer; anything else (https:// added if no scheme) = opened inside the app. The bar shows the current URL and is editable.
- Two routes for public URLs, switched by the icon left of the address bar, which also shows the current page's route: **Phone direct**, or **Via DSH host** (uses an HTTP proxy running on the host machine, e.g. Clash 7890 / tinyproxy 8888, through the encrypted channel; set the port in the browser menu or App settings → Browser). localhost / private addresses always go to the computer.
- Back / Forward / Reload / Stop / Home (start page) / Bookmark buttons; the ⋮ menu has Copy link, Share, Open in system browser, Bookmarks (add / list / delete), History (clearable), Find in page, Desktop site (UA switch), route and host proxy port, and Copy diagnostics.
- External links stay inside the app on the current route instead of jumping to the system browser; links to other computer ports / private addresses open a new preview channel automatically.

**Verification**
- Verified in the sandbox against a LAN-only test host (DSH 0.2.3-alpha.3 / dsh-mobile-plugin 0.5.188, no relay): the DSH web UI renders fully through the preview channel (headless Chromium), the failure page for a port with no service, and the "Via DSH host" route (HTTPS via CONNECT, HTTP/2; passes with Chromium and OkHttp). Behaviour on a real phone and over the relay is not yet verified.

Signed with the same certificate, so it installs over any 1.0.x (in 1.0.4, "Check for updates" upgrades it). AI-generated content is labelled "AI generated".

---

## DSH 移动端 v1.0.4（versionCode: 9）

**修复：内置浏览器白屏**
- 根因一：App 内的回环代理在宿主关闭预览管道时立刻关掉了到 WebView 的 TCP 连接，写队列里还没写给浏览器的响应字节被丢弃（HTTP/1.0、`Connection: close` 的开发服务器以及宿主自己的失败页都是「发完就关」），WebView 收到被截断或空的响应（`ERR_CONTENT_LENGTH_MISMATCH` / `ERR_EMPTY_RESPONSE`）→ 整页空白。现在按「写完 → 半关 → 等浏览器读完」的顺序收尾。
- 根因二：管道建不起来（握手失败，例如真机上的 `EOFException`）时旧版只关连接、不给浏览器任何内容。现在由 App 写一张 502 诊断页：HTTP 码、宿主错误码、契约端点、线路、目标、时间。
- 根因三：DSH 网页版会用浏览器的 Origin 比对宿主的 `localhost:<web 端口>`，本机端口不一致时主脚本 / 样式全部 403 → 白屏。现在网页版强制本机端口与电脑 web 端口同号，占用时明确报错；同时在 `::1` 同号监听。
- 浏览器页：加载进度条与转圈；WebView 层失败（连不上 / 超时 / 渲染进程退出）盖一张错误卡，可「重试」「复制诊断信息」（含 WebView 版本、代理统计、页面控制台错误）；页面返回 4xx/5xx 时顶部提示。
- 已在沙箱里用无头 Chromium + 本地局域网测试宿主（DSH 0.2.3-alpha.3 / dsh-mobile-plugin 0.5.188，未连中转）端到端验证：开发服务器页面（HTML/CSS/PNG/JS/3 MB 二进制）、DSH 网页版完整渲染、宿主 502 失败页、宿主 403 拒绝的诊断页。

**英文界面补齐**
- 概览、插件 / 市场、模型与渠道、宿主设置、定时任务、工作区 / 文件 / Git、子代理、MCP / 技能、用量、设备、错误卡片与诊断、对话框与提示、通知、桌面小组件、内置浏览器全部接入中英双语；协议核心（core）自己拼的错误说明也跟随语言。宿主原样返回的文案不翻译。

**新增**
- README 加入真机截图（早期版本）。

用同一签名证书，可直接覆盖安装 1.0.x。AI 生成的内容均带「AI 生成」标识。

---

## DSH Mobile v1.0.4 (versionCode: 9)

**Fix: blank built-in browser**
- Root cause 1: the in-app loopback proxy closed the TCP connection to WebView as soon as the host closed the preview pipe, dropping response bytes still queued for the browser (HTTP/1.0 or `Connection: close` dev servers and the host's own failure page all close right after sending). WebView got truncated or empty responses (`ERR_CONTENT_LENGTH_MISMATCH` / `ERR_EMPTY_RESPONSE`) and showed a blank page. Shutdown is now drain → half-close → let the browser finish reading.
- Root cause 2: when the pipe could not be established (handshake failure, e.g. the `EOFException` seen on a real phone) the old proxy closed the connection without sending anything. The app now serves a 502 diagnostic page: HTTP code, host error code, contract endpoint, route, target and time.
- Root cause 3: the DSH web UI compares the browser's Origin with the host's `localhost:<web port>`; with a different local port every main script / stylesheet got 403 → blank page. Web UI mode now requires the local port to equal the computer's web port and reports a clear error if it is busy; the proxy also listens on `::1`.
- Browser screen: progress bar and spinner; WebView-level failures (refused / timeout / renderer gone) are covered by an error card with Retry and Copy diagnostics (WebView version, proxy counters, page console errors); a banner for 4xx/5xx page responses.
- Verified end to end in the sandbox with headless Chromium and a LAN-only test host (DSH 0.2.3-alpha.3 / dsh-mobile-plugin 0.5.188, not connected to any relay): dev-server page (HTML/CSS/PNG/JS/3 MB binary), full DSH web UI rendering, host 502 failure page, and the diagnostic page for a host 403 refusal.

**English UI completed**
- Overview, plugins / market, models & channels, host settings, schedules, workspaces / files / Git, subagents, MCP / skills, usage, devices, error cards & diagnostics, dialogs & toasts, notifications, the widget and the built-in browser are now bilingual; error explanations generated by the protocol core follow the language too. Text returned verbatim by the host is not translated.

**Also**
- Real-device screenshots (early versions) in the README.

Signed with the same certificate; installs over any 1.0.x. AI-generated content is labeled "AI generated".

---

## DSH 移动端 v1.0.3（versionCode: 8）

对齐鸿蒙客户端与移动端契约的几项差距：

**新功能**
- **离线缓存**：会话列表和每个会话最近 200 条消息按电脑分开存在手机上；断网或中转断开时显示缓存（标明时间），联网后自动刷新；记住每个会话的阅读位置。「App 设置 → 离线缓存」可查看占用和清空。
- **排队消息可反悔**：运行中排队的消息在 AI 处理前可以编辑、撤回，或一键改为立即插话；发出的消息行会标「已插话注入当前步」或「已排队」，发送后开关自动复位为排队。
- **本轮结束摘要卡**：一轮跑完（或停止）后，在对话末尾显示改了哪些文件（行数，点开看 diff）、产出文件现在还在不在、做了什么 / 看到了什么 / 没做完的 / 对外发出几次。
- **全局默认模型选择器**：在「模型与渠道 → 默认模型与提供方」里直接选。App 会先在宿主设置里确认默认模型的唯一存放位置，写入后读回校验，对不上就尝试恢复原值；确认不了就只读并说明原因，不会乱写配置。
- **宿主语音识别**：电脑上的 DSH 开了语音识别时，手机录音交给电脑识别（解决国产 ROM 没有系统识别服务的问题）；不可用时自动用手机识别。可在「App 设置 → 语音识别」切换。
- **桌面小组件**：显示当前电脑连接状态、运行中 / 待处理数量和最近 4 个会话，点会话直接进入。
- 旁问（插件暂不支持时会如实说明）、团队模式开关、定时任务详情、Git 仓库概览、把会话移动到其它工作区。
- 接口控制台：POST 写操作发送前二次确认，请求体 JSON 实时校验与一键格式化，可直接粘贴完整路径并自动拆出查询参数。
- 聊天、会话列表、App 设置页的文案补齐英文。

**说明**
- 审批「总是允许」规则暂未提供：宿主插件（0.5.144 / 0.5.188）还没有实现 `approval/rules` 接口。
- 宿主语音识别需要在电脑上的 DSH 插件面板「语音」页配好识别服务。

AI 生成的内容均带「AI 生成」标识。用同一签名证书，可直接覆盖安装 1.0.x。

---

## DSH Mobile v1.0.3 (versionCode: 8)

Closes the remaining gaps against the HarmonyOS client and the mobile contract:

**New**
- **Offline cache**: the session list and the latest 200 messages per session are stored on the phone per host; shown (with a timestamp) when offline or the relay drops, refreshed automatically when back online; reading position remembered. See *App settings → Offline cache*.
- **Queued messages**: edit, withdraw, or turn a queued message into an immediate steer before the AI picks it up; sent rows are marked "steered into current step" or "queued", and the toggle resets to queue after sending.
- **End-of-run summary card**: after a turn finishes or is stopped — changed files (line counts, tap for diff), whether artifacts still exist, what was done / seen / left unfinished, outbound action count.
- **Global default-model picker** under *Models & channels → Default model & providers*: locates the single confirmed storage spot in host settings, writes, reads back to verify and restores on mismatch; read-only with an explanation when the location can't be confirmed.
- **Host speech recognition**: when DSH on the computer has a voice provider, the phone records and the computer transcribes (works on ROMs without a system recognizer); falls back to the phone recognizer. Switch under *App settings → Speech recognition*.
- **Home-screen widget**: host status, running / waiting counts and the 4 most recent sessions; tap a session to open it.
- Side question (explains honestly when the plugin doesn't support it), team mode toggle, schedule details, Git repository overview, move a session to another workspace.
- API console: confirmation before POST writes, live JSON validation and formatting, paste full paths with automatic query splitting.
- English strings for chat, session list and app settings.

**Notes**
- "Always allow" approval rules are not available yet: the host plugin (0.5.144 / 0.5.188) has not implemented `approval/rules`.
- Host speech recognition requires a voice provider configured in the plugin panel's Voice page on the computer.

AI-generated content is labelled. Signed with the same certificate as 1.0.x, so it installs over earlier versions directly.
