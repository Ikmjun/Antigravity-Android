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
        versionCode = 1
        versionName = "0.2.0"
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        create("shared") {
            storeFile = file("/workspace/bingapp/ks.jks")
            storePassword = "android"
            keyAlias = "bingproxy"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("shared")
        }
        // 性能包：和 debug 同一套签名与混淆配置，唯一区别是 debuggable = false。
        // Compose 在 debuggable 下会额外做大量调试记录，这是「装完很卡」的主要来源。
        create("fast") {
            initWith(getByName("debug"))
            isDebuggable = false
            matchingFallbacks += listOf("debug")
            signingConfig = signingConfigs.getByName("shared")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            excludes += listOf("**/x86/**", "**/x86_64/**", "**/armeabi-v7a/**")
        }
    }

    sourceSets {
        getByName("main") {
            java.srcDirs("src/main/java", "src/main/kotlin")
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.19.1")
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

    testImplementation("junit:junit:4.13.2")
}
