# DSH 移动端隐私政策 / Privacy Policy

> 本文本为 DSH 移动端（Android 版与鸿蒙版共用同一口径）的隐私政策。
> This document is the privacy policy for DSH Mobile (the same wording applies to the Android and HarmonyOS apps).
>
> 生效日期 / Effective date: 2026-12-23
> 开发者 / Developer: qdmz（个人开发者 / independent developer）
> 联系方式 / Contact: qdmzhost@gmail.com 或 GitHub Issues（https://github.com/qdmz/dsh-android-app/issues）

## 中文

### 一句话概括

DSH 移动端是你自己电脑上 DSH 的遥控器：**我们不运营任何收集你数据的服务器，不收集、不出售、不向第三方提供你的个人信息**。你的对话、文件和配对数据只在你的手机和你自己配对的电脑之间传输，并经端到端加密。

### 我们收集什么

**不收集。** 本应用没有账号系统，没有广告、统计分析或崩溃上报 SDK，不向开发者或任何第三方发送你的使用数据。

应用在本机保存的数据（只存在你的手机上，卸载应用即删除）：

- **配对数据**：与电脑配对后生成的设备密钥、配对凭据和连接地址（局域网 / 中转线路）。设备密钥与凭据经 Android Keystore（鸿蒙版为系统安全存储）加密保存。
- **偏好设置**：主题、语言、通知开关、下载线路等。
- **离线缓存与收藏**：会话列表、最近消息的本地缓存和你星标收藏的内容，可在「App 设置」里一键清空。
- **凭据安全卡（可选功能）**：你主动存入的站点账号等，经系统密钥库加密、生物识别验证后才可查看；「只存手机」的凭据只在你批准时经加密通道一次性下发给你的电脑，不落服务器。

### 数据如何传输（端到端加密）

- 手机与配对电脑之间使用 dsh-mobile v2 协议：业务内容以 AES-256-GCM 端到端加密、HMAC 签名，中转服务器只能看到密文，无法读取你的对话内容。
- 配对通过二维码完成：二维码里是一次性票据，配对回包同样是密文，应用拒绝按明文读取凭据。
- 你在应用内打开的网页（内置浏览器）、检查更新时访问 GitHub、以及你主动配置的第三方插件 / 模型渠道，分别受对应网站与服务的隐私政策约束；这些请求由你的手机直接发起，不经开发者服务器。

### 权限用途

| 权限 | 用途 | 说明 |
|---|---|---|
| 相机 | 扫码配对、扫描通道绑定二维码 | 仅在你打开扫码页时使用；画面在本机识别，不上传、不保存 |
| 麦克风 | 语音输入 | 仅在你点按语音按钮时录音；识别可由手机系统或你配对的电脑完成，录音不发给开发者 |
| 通知 | 审批 / 提问 / 任务完成提醒 | 本地通知，由应用在收到电脑事件时发出；无第三方推送服务收集数据 |
| 生物识别 | 打开凭据安全卡、批准凭据下发 | 调用系统 BiometricPrompt（指纹 / 人脸 / 锁屏密码）；生物特征数据由操作系统处理，应用拿不到也存不下 |
| 网络 | 连接你配对的电脑、检查更新、内置浏览器 | 见上文传输说明 |
| 安装应用 | 应用内更新（下载新版 APK 后交系统安装器） | 仅在你确认更新时；安装包经 SHA-256 校验，校验值固定从 GitHub API 获取 |

拒绝任何一项权限，只会影响对应功能（如不能扫码时可从相册导入配对码），不影响其它使用。

### 第三方服务

- **GitHub**：检查与下载应用更新、打开项目主页 / 隐私政策 / 问题反馈时访问。
- **你自己的电脑与插件**：DSH 本体、移动端插件、消息通道插件、模型渠道等由你自行部署与配置，其数据处理取决于你的配置（例如模型请求会发给你选定的模型服务商）。
- 除此之外，本应用不接入广告、统计或社交 SDK。

### 你的权利与数据删除

- 解除配对：在应用内「设备与连接」解除与某台电脑的配对，对应凭据即失效。
- 清空缓存：「App 设置 → 离线缓存」一键清空本地会话缓存。
- 彻底删除：卸载应用即删除全部本地数据（配对、缓存、收藏、凭据卡）。电脑上的数据请在电脑端自行处理。
- 如有疑问或投诉，通过上方邮箱或 GitHub Issues 联系：1 个工作日内响应，15 个工作日内处理完毕。

### 未成年人

本应用面向开发者与自托管用户，不面向 14 周岁以下未成年人，也不收集未成年人信息。

### 政策变更

政策如有变更，会更新本文件并在应用更新说明中注明；重大变更会在应用内提示。

---

## English

### In short

DSH Mobile is a remote control for DSH running on your own computer. **We operate no server that collects your data; we do not collect, sell, or share your personal information with third parties.** Your conversations, files and pairing data travel only between your phone and the computer you paired, end-to-end encrypted.

### What we collect

**Nothing.** The app has no account system, no ads, analytics or crash-reporting SDKs, and sends no usage data to the developer or any third party.

Data stored locally on your phone only (removed when you uninstall):

- **Pairing data**: the device key, pairing credential and connection routes (LAN / relay) created when you pair with your computer. Keys and credentials are encrypted with Android Keystore (system secure storage on HarmonyOS).
- **Preferences**: theme, language, notification toggles, download route, etc.
- **Offline cache & favorites**: cached session lists, recent messages and items you starred; clearable in App settings.
- **Credential vault (optional)**: site accounts you choose to save, encrypted with the system keystore and shown only after biometric verification. "Phone-only" credentials are sent once, over the encrypted channel to your computer, only when you approve; they are never stored on a server.

### How data travels (end-to-end encryption)

- Phone ↔ paired computer uses the dsh-mobile v2 protocol: payloads are AES-256-GCM end-to-end encrypted and HMAC-signed. A relay server sees only ciphertext and cannot read your conversations.
- Pairing uses a QR code containing a one-time ticket; the pairing reply is ciphertext too, and the app refuses to read credentials in plain text.
- Web pages you open in the built-in browser, update checks against GitHub, and third-party plugins / model providers you configure are governed by their own privacy policies. Those requests go directly from your phone, never through a developer server.

### Permissions

| Permission | Purpose | Notes |
|---|---|---|
| Camera | Scan pairing / channel-binding QR codes | Only while the scanner is open; frames are decoded on-device, never uploaded or saved |
| Microphone | Voice input | Only while you hold/tap the voice button; recognition runs on the phone or your paired computer, recordings never go to the developer |
| Notifications | Approval / question / task-done alerts | Local notifications raised by the app; no third-party push service collects data |
| Biometrics | Open the credential vault, approve credential release | System BiometricPrompt (fingerprint / face / screen lock); biometric data is handled by the OS — the app never sees or stores it |
| Network | Connect to your paired computer, update checks, built-in browser | See transport notes above |
| Install packages | In-app updates (hand the downloaded APK to the system installer) | Only when you confirm an update; the package is SHA-256 verified, with the checksum fetched only from the GitHub API |

Denying any permission only disables the related feature (e.g. import the pairing code from your album instead of scanning); the rest of the app keeps working.

### Third-party services

- **GitHub**: update checks/downloads and opening the project page, this policy, or issue tracker.
- **Your own computer and plugins**: DSH itself, the mobile plugin, channels plugin and model providers are deployed and configured by you; how they handle data depends on your configuration (e.g. model requests go to the provider you chose).
- Otherwise the app integrates no advertising, analytics or social SDKs.

### Your rights & deleting data

- Unpair: remove a computer under "Devices & links"; its credential stops working.
- Clear cache: App settings → Offline cache.
- Full deletion: uninstalling removes all local data (pairing, cache, favorites, credential vault). Data on your computer is managed on the computer.
- Questions or complaints: use the email or GitHub Issues above — we respond within 1 business day and resolve within 15 business days.

### Children

The app is built for developers and self-hosters, is not directed at children under 14, and collects no children's information.

### Changes

Changes will be made in this file and noted in release notes; material changes will be announced in the app.
