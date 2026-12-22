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
        assertTrue(Onboarding.companionInstall().endsWith("| sudo bash -s -- --all"))
        assertTrue(Onboarding.channelsInstall.contains("dsh-mobile-channels"))
    }

    /** 引导里的脚本路径必须真实存在（仓库里改名会在这里先失败）。 */
    @Test fun scriptsExistInRepo() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.firstOrNull { File(it, "scripts/install-linux.sh").exists() }
            ?: return // 不在仓库里跑（如打包后的产物）时跳过
        assertTrue(File(root, "scripts/install-windows.ps1").exists())
        assertTrue(File(root, "host-tools/companion/install.sh").exists())
    }
}
