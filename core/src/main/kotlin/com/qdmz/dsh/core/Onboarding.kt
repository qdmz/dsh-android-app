package com.qdmz.dsh.core

/**
 * 新用户欢迎引导（v1.1.4）：命令与显示条件，界面在 app/ui/screens/WelcomeGuideScreen.kt。
 * 命令与 docs/beginner-guide.md、scripts/install-linux.sh、scripts/install-windows.ps1 保持一致。
 */
object Onboarding {
    const val PAGE_COUNT = 4
    const val REPO_RAW_CDN = "https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main"
    const val REPO_RAW_GITHUB = "https://raw.githubusercontent.com/qdmz/dsh-android-app/main"
    const val GUIDE_URL = "https://github.com/qdmz/dsh-android-app/blob/main/docs/beginner-guide.md"
    const val GUIDE_URL_EN = "https://github.com/qdmz/dsh-android-app/blob/main/docs/beginner-guide.en.md"
    const val DEFAULT_PORT = 3080

    /** 首次启动：还没配对任何电脑、也没看过（或跳过）引导时才自动显示。 */
    fun shouldAutoShow(pairedHosts: Int, seen: Boolean): Boolean = pairedHosts == 0 && !seen

    /** Linux / macOS 一键部署（普通用户运行，不要 sudo 整个脚本）。 */
    fun unixInstall(github: Boolean = false): String =
        "curl -fsSL ${if (github) REPO_RAW_GITHUB else REPO_RAW_CDN}/scripts/install-linux.sh | bash"

    /** Windows 一键部署（普通 PowerShell，不需要管理员；先下载到临时目录再执行，失败不会关掉当前窗口）。 */
    fun windowsInstall(github: Boolean = false): String =
        "irm ${if (github) REPO_RAW_GITHUB else REPO_RAW_CDN}/scripts/install-windows.ps1 -OutFile \$env:TEMP\\dsh-install.ps1; " +
            "powershell -ExecutionPolicy Bypass -File \$env:TEMP\\dsh-install.ps1"

    /** profile 方式启动（一键脚本生成的启动脚本里就是这条）。 */
    fun startCommand(profile: String = "web", port: Int = DEFAULT_PORT): String {
        val dir = "~/.dsh/profiles/$profile/node_modules/dsh-mobile-plugin"
        return "dsh web --no-open --port $port --patch $dir/cordis.patch.yml --patch $dir/cordis.mobile-host.yml"
    }

    /** 手机连接必需：DSH 官方移动端插件（作者 WNLUO），一键脚本会自动装进 profile。 */
    const val PLUGIN_NAME = "dsh-mobile-plugin"
    const val PLUGIN_AUTHOR = "WNLUO"
    const val PLUGIN_REPO = "https://github.com/WNLUO/dsh-mobile-plugin"

    /** 已经装好 DSH 的用户只需装插件（与 install-linux.sh / install-windows.ps1 同一条）。 */
    fun pluginAdd(profile: String = "web"): String = "dsh plugin --profile $profile add $PLUGIN_NAME"

    /** 装完插件后以 profile 方式重启 DSH（`dsh web` 即 `dsh --profile web`；插件作为 profile bundle 自动加载）。 */
    fun restartCommand(profile: String = "web"): String = if (profile == "web") "dsh web" else "dsh --profile $profile"

    /** 无图形界面的服务器：终端打印配对二维码与邀请文本。 */
    const val PAIR_CLI = "dsh-mobile-plugin-pair"

    /** 插件装在 profile 的 node_modules 里，PAIR_CLI 默认不在全局 PATH，用完整路径最稳。 */
    fun pairCommand(profile: String = "web"): String = "~/.dsh/profiles/$profile/node_modules/.bin/$PAIR_CLI"

    /** 服务器扩展包（凭据 / 连接器 / 终端 / 服务器浏览器 / Agent 协作群）。 */
    fun companionInstall(github: Boolean = false): String = DshCompanion.installCommand(listOf("all"), github = github)

    /** 消息通道插件（微信 / QQ / 飞书 / 钉钉 / Telegram）。 */
    val channelsInstall: String get() = MobileChannels.INSTALL_COMMAND

    /** 快照/回滚 + git pull/push 独立插件（与移动插件并存，移动插件升级不覆盖它）。 */
    const val DEVTOOLS_NAME = "dsh-mobile-devtools"
    // 0.3.3 增加 SSH 密钥和仓库克隆；不要再推荐缺少这些路由的旧包。
    const val DEVTOOLS_VERSION = "0.3.3"

    /**
     * devtools 暂未上 npm / 公开 Release，安装口径是本地 tgz：先把
     * dsh-mobile-devtools-<版本>.tgz 放进持久目录 ~/.dsh/packages/（别放 /tmp，
     * profile 重装/升级时还要靠它重装），再装进 profile 并确认 bundles 登记。
     * 一键脚本同口径：install-linux.sh --with-devtools / install-windows.ps1 -WithDevtools。
     */
    fun devtoolsInstall(profile: String = "web"): String =
        "mkdir -p ~/.dsh/packages  # 先把 dsh-mobile-devtools-$DEVTOOLS_VERSION.tgz 放进这个目录\n" +
            "dsh plugin --profile $profile add ~/.dsh/packages/dsh-mobile-devtools-$DEVTOOLS_VERSION.tgz"
}
