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
    }
    versionCatalogs {
        create("libs") { from(files("../gradle/libs.versions.toml")) }
    }
}
rootProject.name = "dsh-desktop"
include(":core")
project(":core").projectDir = file("../core")
