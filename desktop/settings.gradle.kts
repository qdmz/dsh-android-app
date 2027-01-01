// DSH 桌面版（Windows / Linux）：独立 Gradle 构建，不进安卓根工程，安卓 CI 不受影响。
// 直接复用仓库根的 core/ 模块（纯 JVM 协议层），以及 app/ 中与平台无关的界面源码（见 build.gradle.kts）。
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
        google()
    }
}
dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
        // 内置终端用的 JediTerm（JetBrains 终端模拟器，LGPL-3.0）只发布在 JetBrains 的仓库，仅从这里取它
        maven("https://packages.jetbrains.team/maven/p/ij/intellij-dependencies") {
            content { includeGroup("org.jetbrains.jediterm") }
        }
    }
    versionCatalogs {
        create("libs") { from(files("../gradle/libs.versions.toml")) }
    }
}
rootProject.name = "dsh-desktop"
include(":core")
project(":core").projectDir = file("../core")
