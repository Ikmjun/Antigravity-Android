import java.io.File
import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.agyapp.client"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "com.agyapp.client"
        minSdk = 33
        targetSdk = 37
        versionCode = 11
        versionName = "0.4.0"
        ndk {
            abiFilters += "arm64-v8a"
        }
        // 主版标签用字符串资源；selfdev 版在下面 buildTypes 里覆盖成「AGY 自改」
        manifestPlaceholders["appLabel"] = "@string/app_name"
    }

    signingConfigs {
        // 开源版：不把任何 keystore/口令写进仓库。
        // 通过环境变量提供（CI 用 GitHub Secrets 注入）；未提供时回落到 debug 签名，保证能本地构建。
        create("shared") {
            val ksPath = System.getenv("AGY_KEYSTORE") ?: ""
            if (ksPath.isNotBlank() && file(ksPath).exists()) {
                storeFile = file(ksPath)
                storePassword = System.getenv("AGY_KEYSTORE_PASSWORD") ?: ""
                keyAlias = System.getenv("AGY_KEY_ALIAS") ?: ""
                keyPassword = System.getenv("AGY_KEY_PASSWORD") ?: ""
            } else {
                // CI 里没有现成文件：把 secrets 里的 base64 keystore 落到临时文件再用，
                // 保证每次 CI 构建的签名证书一致（否则 debug 签名每次随机生成，
                // 用户装新版本会报 INSTALL_FAILED_UPDATE_INCOMPATIBLE）。
                val b64 = System.getenv("AGY_KEYSTORE_B64") ?: ""
                if (b64.isNotBlank()) {
                    val out = File(project.layout.buildDirectory.get().asFile, "ci-signing.jks")
                    out.parentFile.mkdirs()
                    out.writeBytes(Base64.getDecoder().decode(b64.trim()))
                    storeFile = out
                    storePassword = System.getenv("AGY_KEYSTORE_PASSWORD") ?: "android"
                    keyAlias = System.getenv("AGY_KEY_ALIAS") ?: "androiddebugkey"
                    keyPassword = System.getenv("AGY_KEY_PASSWORD") ?: "android"
                }
            }
        }
    }

    // 有外部 keystore 就用 shared，否则用 debug 默认签名（开源仓库裸构建可跑）
    val sharedReady = signingConfigs.getByName("shared").storeFile != null
    val releaseSigning = if (sharedReady) signingConfigs.getByName("shared")
        else signingConfigs.getByName("debug")

    buildTypes {
        debug {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = releaseSigning
        }
        // 开发验证包：与 debug 同签名/同 applicationId（可直接覆盖安装），唯一区别是不做 R8 压缩混淆，
        // 改一行代码时省掉整轮 minify/资源压缩，构建明显更快。
        create("dev") {
            initWith(getByName("debug"))
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = releaseSigning
            matchingFallbacks += listOf("debug")
        }
        // 性能包：和 debug 同一套签名与混淆配置，唯一区别是 debuggable = false。
        // Compose 在 debuggable 下会额外做大量调试记录，这是「装完很卡」的主要来源。
        create("fast") {
            initWith(getByName("debug"))
            isDebuggable = false
            matchingFallbacks += listOf("debug")
            signingConfig = releaseSigning
            versionNameSuffix = "-fast"
        }
        // 「自改版」：独立包名 com.agyapp.client.selfdev，可与主版共存——
        // 主版里跑着的 Codex 修改源码后构建并安装这个包，不会把正在跑的自己杀掉；
        // 运行时数据（/data/local/tmp/agy 下的 agy 运行时、账号、Linux 环境、Codex 登录态）与主版共用，
        // 首次启动时会把主版的会话与设置拷一份过来（见 DevSeed）。
        create("selfdev") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".selfdev"
            versionNameSuffix = "-selfdev"
            matchingFallbacks += listOf("debug")
            signingConfig = releaseSigning
            manifestPlaceholders["appLabel"] = "AGY 自改"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            excludes += listOf("**/x86/**", "**/x86_64/**", "**/armeabi-v7a/**")
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }

    lint {
        abortOnError = false
    }

    sourceSets {
        getByName("main") {
            java.srcDirs("src/main/java", "src/main/kotlin")
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.activity:activity-compose:1.12.0")

    // 与 COUI-Kit 同一套 compose 版本（库按 1.13.0 / material3 1.5.0 编译）
    implementation("androidx.compose.foundation:foundation:1.13.0")
    implementation("androidx.compose.runtime:runtime:1.13.0")
    implementation("androidx.compose.ui:ui:1.13.0")
    implementation("androidx.compose.animation:animation:1.13.0")
    implementation("androidx.compose.material3:material3:1.5.0")

    // COUI-Kit：settings.gradle.kts 里按源码复合构建，版本号不参与解析
    implementation("io.github.itoseo:coui:17.0.0")
    implementation("io.github.itoseo:coui-icons:17.0.0")

    // 插件市场的图标加载（PNG/JPEG 走 coil，SVG 有 77 个，用 coil-svg 一并支持）
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-svg:2.7.0")

    // 端侧中文 OCR 兜底（无障碍/VH 均不可用时）
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")

    // Shizuku：免 root 时用 shell(uid2000) 身份执行 agent 二进制（Android 禁止 app 直接执行 app_data_file 的 ELF）
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    // 虚拟屏隐藏 API 调用（DisplayManagerGlobal / IActivityManager 等）
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:6.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")

    // Robolectric + Compose UI 测试
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.compose.ui:ui-test-junit4:1.13.0")
    testImplementation("androidx.test:core:1.6.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest:1.13.0")
}
