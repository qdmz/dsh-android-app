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
        versionCode = (System.getenv("DSH_VERSION_CODE") ?: "29").toInt()
        versionName = System.getenv("DSH_VERSION_NAME") ?: "1.1.10"
        resourceConfigurations += listOf("zh-rCN", "en")
    }

    signingConfigs {
        // 固定 debug keystore 入仓：CI 无正式密钥时用它签，保证每次构建签名一致、可覆盖升级（仅 debug 用途）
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
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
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
        abortOnError = false
        checkReleaseBuilds = false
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
