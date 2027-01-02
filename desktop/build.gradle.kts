import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    id("org.jetbrains.compose") version "1.7.3"
}

// 桌面版版本号：推 tag desktop-vX.Y.Z 时由 CI 经 DSH_DESKTOP_VERSION 传入，本地默认值随发版更新。
val desktopVersion: String = (System.getenv("DSH_DESKTOP_VERSION") ?: "0.5.1").removePrefix("desktop-v").removePrefix("v")

group = "com.qdmz.dsh"
version = desktopVersion

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin { jvmToolchain(17) }

// 共享 app/ 里与平台无关的界面与数据源码：不复制，直接编译同一份文件。
// 下面排除的是安卓专有入口（Activity、小组件、前台服务、WebView 页等），桌面版在 src/main/kotlin/desk/ 下给出同包同名 API 的替代实现
// （替代文件放在 desk/ 目录、以 Desk 结尾命名，路径不以 com/qdmz/dsh 开头，不会被这里的排除规则误伤）。
// 安卓 API 的最小桌面兼容层在 src/main/kotlin/desk/compat/（android.content.Context、SharedPreferences、Uri、Toast 等）。
val sharedAppSrc = "../app/src/main/java"
val excludedShared = listOf(
    // 安卓入口与系统组件
    "com/qdmz/dsh/DshApp.kt",
    "com/qdmz/dsh/MainActivity.kt",
    "com/qdmz/dsh/ProcessTextActivity.kt",
    "com/qdmz/dsh/AppFlavor.kt",
    "com/qdmz/dsh/widget/**",
    "com/qdmz/dsh/notify/Notifier.kt",
    "com/qdmz/dsh/notify/WatchService.kt",
    "com/qdmz/dsh/update/**",
    // 桌面版有自己的实现（同包同名 API）
    "com/qdmz/dsh/ui/Root.kt",
    "com/qdmz/dsh/data/AppState.kt",
    "com/qdmz/dsh/data/Favorites.kt",
    "com/qdmz/dsh/ui/components/VoiceInput.kt",
    "com/qdmz/dsh/ui/components/DeviceAuth.kt",
    "com/qdmz/dsh/ui/screens/ChatAttachments.kt",
    "com/qdmz/dsh/ui/screens/PairScreen.kt",
    "com/qdmz/dsh/ui/screens/ArtifactScreen.kt",
    "com/qdmz/dsh/ui/screens/BrowserScreen.kt",
    "com/qdmz/dsh/ui/screens/ServerBrowserScreen.kt",
    "com/qdmz/dsh/ui/screens/TerminalScreen.kt",
    "com/qdmz/dsh/ui/screens/ExtensionsScreen.kt",
    "com/qdmz/dsh/ui/screens/LocalFilesIo.kt",
)

sourceSets {
    main {
        kotlin {
            srcDir(sharedAppSrc)
            excludedShared.forEach { exclude(it) }
        }
    }
}

val genDir = layout.buildDirectory.dir("generated/buildconfig")
val genBuildConfig by tasks.registering {
    val v = desktopVersion
    outputs.dir(genDir)
    inputs.property("v", v)
    doLast {
        val parts = v.split('.', '-').mapNotNull { it.toIntOrNull() } + listOf(0, 0, 0)
        val code = parts[0] * 10000 + parts[1] * 100 + parts[2]
        val f = genDir.get().file("com/qdmz/dsh/BuildConfig.kt").asFile
        f.parentFile.mkdirs()
        f.writeText(
            "package com.qdmz.dsh\n\n" +
                "object BuildConfig {\n" +
                "    const val VERSION_NAME: String = \"$v\"\n" +
                "    const val VERSION_CODE: Int = $code\n" +
                "    const val DEBUG: Boolean = false\n" +
                "    const val PLATFORM: String = \"desktop\"\n" +
                "}\n"
        )
    }
}
sourceSets.main { kotlin.srcDir(genDir) }
tasks.named("compileKotlin") { dependsOn(genBuildConfig) }

dependencies {
    implementation(project(":core"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(compose.foundation)
    implementation(libs.kotlinx.coroutines.core)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.zxing:javase:3.5.3")
    // 内置终端：JediTerm 3.53（Swing 组件，经 SwingPanel 嵌进 Compose；3.54 起依赖 Kotlin 2.1 标准库，先停在 3.53）
    implementation("org.jetbrains.jediterm:jediterm-core:3.53")
    implementation("org.jetbrains.jediterm:jediterm-ui:3.53")
    // 内嵌浏览器（扩展页 / 浏览器页）：JCEF（Chromium Embedded Framework 的 Java 绑定）。安装包只带 Java 部分（约 2.5 MB），
    // Chromium 本体（每平台约 150 MB）在用户第一次打开内嵌页时按需下载到数据目录，SHA-256 固定在 DeskCef.kt 里核对。
    implementation("me.friwi:jcefmaven:146.0.10")
    // JNA：Windows DPAPI（Crypt32）保护本机密钥；本机语音识别（Vosk 原生库按需下载，不随安装包分发）经 JNA 调用。
    implementation("net.java.dev.jna:jna:5.14.0")
    implementation("net.java.dev.jna:jna-platform:5.14.0")
    // 聊天图片压缩：ImageIO 读 WebP（TwelveMonkeys，BSD 许可）
    implementation("com.twelvemonkeys.imageio:imageio-webp:3.12.0")
    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
}

compose.desktop {
    application {
        mainClass = "com.qdmz.dsh.desktop.MainKt"
        jvmArgs += listOf("-Dfile.encoding=UTF-8", "-Dsun.stdout.encoding=UTF-8")
        // JCEF（内嵌浏览器）在 JDK 17 上需要访问 AWT 内部类
        jvmArgs += listOf("--add-opens=java.desktop/sun.awt=ALL-UNNAMED", "--add-opens=java.desktop/java.awt=ALL-UNNAMED", "--add-opens=java.desktop/java.awt.peer=ALL-UNNAMED")
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe, TargetFormat.Deb, TargetFormat.Rpm)
            packageName = "DSH-Desktop"
            packageVersion = desktopVersion
            // 安装包元数据用 ASCII：WiX 默认代码页 1252，中文会让 MSI 构建失败
            description = "DSH Desktop - client for DeepSeek Harness hosts"
            vendor = "qdmz"
            copyright = "© 2026 qdmz. MIT License."
            licenseFile.set(project.file("../LICENSE"))
            // jlink 精简运行时需要的模块（OkHttp/TLS、AWT、首选项、加密、桌面集成）
            modules("java.desktop", "java.logging", "java.management", "java.net.http", "java.sql", "jdk.crypto.ec", "jdk.unsupported", "java.naming", "jdk.charsets", "java.prefs", "jdk.accessibility", "jdk.httpserver", "jdk.zipfs")
            windows {
                menuGroup = "DSH"
                shortcut = true
                menu = true
                dirChooser = true
                perUserInstall = true
                upgradeUuid = "6a3f0c4e-6c2a-4d5e-9a7b-3e5d2f1c8b90"
                iconFile.set(project.file("icons/dsh.ico"))
            }
            linux {
                packageName = "dsh-desktop"
                debMaintainer = "qdmz <qdmzhost@gmail.com>"
                menuGroup = "Development"
                appCategory = "Development"
                shortcut = true
                iconFile.set(project.file("icons/dsh.png"))
            }
        }
        buildTypes.release.proguard { isEnabled.set(false) }
    }
}

tasks.test {
    useJUnit()
    // CI 日志里能看到每个测试通过 / 跳过（例如本机语音识别端到端在下载失败时跳过）
    testLogging { events("passed", "skipped", "failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

// 沙箱/本地快速类型检查用：打印编译类路径
tasks.register("printCp") {
    val cp = configurations.named("compileClasspath")
    doLast { println("CP=" + cp.get().resolve().joinToString(":")) }
}
tasks.register("printRuntimeCp") {
    val cp = configurations.named("runtimeClasspath")
    doLast { println("RCP=" + cp.get().resolve().joinToString(":")) }
}
