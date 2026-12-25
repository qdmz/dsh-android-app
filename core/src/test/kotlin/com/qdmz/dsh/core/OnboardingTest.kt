package com.qdmz.dsh.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OnboardingTest {
    @Test fun autoShowOnlyWhenUnpairedAndUnseen() {
        assertTrue(Onboarding.shouldAutoShow(0, false))
        assertFalse(Onboarding.shouldAutoShow(0, true))
        assertFalse(Onboarding.shouldAutoShow(1, false))
        assertFalse(Onboarding.shouldAutoShow(2, true))
    }

    @Test fun installCommands() {
        assertEquals("curl -fsSL https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/scripts/install-linux.sh | bash", Onboarding.unixInstall())
        assertEquals("curl -fsSL https://raw.githubusercontent.com/qdmz/dsh-android-app/main/scripts/install-linux.sh | bash", Onboarding.unixInstall(github = true))
        val w = Onboarding.windowsInstall()
        assertTrue(w.startsWith("irm https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/scripts/install-windows.ps1 -OutFile"))
        assertTrue(w.contains("-ExecutionPolicy Bypass -File \$env:TEMP\\dsh-install.ps1"))
        assertTrue(Onboarding.windowsInstall(true).contains("raw.githubusercontent.com"))
        assertTrue(Onboarding.startCommand().startsWith("dsh web --no-open --port 3080 --patch ~/.dsh/profiles/web/node_modules/dsh-mobile-plugin/cordis.patch.yml"))
        assertEquals("dsh plugin --profile web add dsh-mobile-plugin", Onboarding.pluginAdd())
        assertEquals("dsh web", Onboarding.restartCommand())
        assertEquals("dsh --profile mobile", Onboarding.restartCommand("mobile"))
        assertEquals("~/.dsh/profiles/web/node_modules/.bin/dsh-mobile-plugin-pair", Onboarding.pairCommand())
        assertEquals("https://github.com/WNLUO/dsh-mobile-plugin", Onboarding.PLUGIN_REPO)
        assertTrue(Onboarding.companionInstall().endsWith("| sudo bash -s -- --all"))
        assertTrue(Onboarding.channelsInstall.contains("dsh-mobile-channels"))
        assertTrue(Onboarding.devtoolsInstall().contains("dsh plugin --profile web add ~/.dsh/packages/dsh-mobile-devtools-0.1.0.tgz"))
    }

    /** 引导里的脚本路径必须真实存在（仓库里改名会在这里先失败）。 */
    @Test fun scriptsExistInRepo() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.firstOrNull { File(it, "scripts/install-linux.sh").exists() }
            ?: return // 不在仓库里跑（如打包后的产物）时跳过
        assertTrue(File(root, "scripts/install-windows.ps1").exists())
        assertTrue(File(root, "host-tools/companion/install.sh").exists())
        // 「只装插件」命令必须与一键脚本实际执行的一致
        assertTrue(File(root, "scripts/install-linux.sh").readText().contains("dsh plugin --profile \"\$PROFILE\" add dsh-mobile-plugin"))
        assertTrue(File(root, "scripts/install-windows.ps1").readText().contains("dsh plugin --profile \$Profile add dsh-mobile-plugin"))
        assertTrue(File(root, "docs/beginner-guide.md").readText().contains(Onboarding.pluginAdd()))
        assertTrue(File(root, "docs/beginner-guide.en.md").readText().contains(Onboarding.pluginAdd()))
        // 快照插件：一键脚本可选开关与指南命令口径一致（tgz 持久目录 ~/.dsh/packages/）
        assertTrue(File(root, "scripts/install-linux.sh").readText().contains("--with-devtools"))
        assertTrue(File(root, "scripts/install-windows.ps1").readText().contains("-WithDevtools"))
        assertTrue(File(root, "docs/beginner-guide.md").readText().contains("dsh plugin --profile web add ~/.dsh/packages/dsh-mobile-devtools-0.1.0.tgz"))
        assertTrue(File(root, "docs/beginner-guide.en.md").readText().contains("dsh plugin --profile web add ~/.dsh/packages/dsh-mobile-devtools-0.1.0.tgz"))
    }
}
