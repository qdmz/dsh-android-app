plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Robolectric 运行时 android-all（截图测试用）：经 Gradle 下载并缓存，避免 Robolectric 自己直连 Maven Central 被限流（HTTP 429）
val robolectricRuntime: Configuration by configurations.creating
dependencies { robolectricRuntime("org.robolectric:android-all-instrumented:15-robolectric-12650502-i7") }
val robolectricJarsDir = layout.buildDirectory.dir("robolectric-jars")
val copyRobolectricJars by tasks.registering(Copy::class) {
    from(robolectricRuntime)
    into(robolectricJarsDir)
}

val keystorePath: String? = System.getenv("DSH_KEYSTORE_FILE")

android {
    namespace = "com.qdmz.dsh"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.qdmz.dsh"
        minSdk = 26
        targetSdk = 35
        versionCode = (System.getenv("DSH_VERSION_CODE") ?: "37").toInt()
        versionName = System.getenv("DSH_VERSION_NAME") ?: "1.1.18"
        resourceConfigurations += listOf("zh-rCN", "en")
    }

    signingConfigs {
        // 公开的固定密钥仅用于调试；独立包名便于测试，不覆盖已配对的正式版。
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
            storeType = "PKCS12"
        }
        if (keystorePath != null && file(keystorePath).exists()) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("DSH_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("DSH_KEY_ALIAS")
                keyPassword = System.getenv("DSH_KEY_PASSWORD")
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            manifestPlaceholders["appLabel"] = "DSH Debug"
        }
        release {
            manifestPlaceholders["appLabel"] = "@string/app_name"
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // v1.1.11：release 只认正式密钥，绝不回落 debug 签名（回落会产出能装但升不了级的包）。
            // 无正式密钥时 signingConfig 为空，由下方任务守卫在打包前直接报错；
            // 单元测试 / lint 不打包，不受影响（CI 在 assembleRelease 前注入 Secrets 密钥）。
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources.excludes += listOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/versions/9/previous-compilation-data.bin")
    }
    testOptions {
        unitTests {
            // 截图测试（Robolectric + Roborazzi）：-PdshScreenshots=true 时才跑，输出到 build/screenshots/
            isIncludeAndroidResources = true
            all {
                if (project.findProperty("dshScreenshots") != "true") it.exclude("**/screenshots/**")
                it.systemProperty("dsh.screenshots", (project.findProperty("dshScreenshots") ?: "false").toString())
                it.systemProperty("dsh.shotsDir", layout.buildDirectory.dir("screenshots").get().asFile.absolutePath)
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                if (project.findProperty("dshScreenshots") == "true") {
                    // CI 会先从 Google 的 Maven Central 镜像下载到这里；本地没有时再经 Gradle 取
                    val jar = robolectricJarsDir.get().file("android-all-instrumented-15-robolectric-12650502-i7.jar").asFile
                    if (!jar.exists()) it.dependsOn(copyRobolectricJars)
                    it.systemProperty("roborazzi.test.record", "true")
                    it.systemProperty("robolectric.offline", "true")
                    it.systemProperty("robolectric.dependency.dir", robolectricJarsDir.get().asFile.absolutePath)
                }
                it.maxHeapSize = "3g"
            }
        }
    }
    lint {
        // v1.1.11：release lint 的 Error 级问题直接拦截构建（Warning 不拦）
        abortOnError = true
        checkReleaseBuilds = true
    }
}

// release 打包守卫：没有正式密钥（DSH_KEYSTORE_FILE 指向的文件 + 三个密码/别名环境变量）
// 就直接失败，不产出 debug 签名或未签名的 release 包。只拦打包类任务，
// testReleaseUnitTest / lintRelease 等不打包的任务照常可跑。
val releaseSigningReady = keystorePath != null && file(keystorePath).exists() &&
    !System.getenv("DSH_KEYSTORE_PASSWORD").isNullOrEmpty() &&
    !System.getenv("DSH_KEY_ALIAS").isNullOrEmpty() &&
    !System.getenv("DSH_KEY_PASSWORD").isNullOrEmpty()
tasks.configureEach {
    if (name in setOf("assembleRelease", "bundleRelease", "packageRelease", "signReleaseBundle")) {
        doFirst {
            if (!releaseSigningReady) throw GradleException(
                "release 构建缺少正式签名密钥：请设置 DSH_KEYSTORE_FILE（密钥文件路径）、" +
                    "DSH_KEYSTORE_PASSWORD、DSH_KEY_ALIAS、DSH_KEY_PASSWORD。" +
                    "为避免产出 debug 签名包，构建已中止（本地调试请用 assembleDebug）。")
        }
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.security.crypto)
    implementation(libs.zxing.embedded)
    implementation(libs.androidx.webkit)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
