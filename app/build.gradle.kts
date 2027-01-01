// app 模块 —— 最小验证 Demo
//
// ⚠️ 关键点：
//  1. jniLibs 指向 Rust 产物 + libmpv 产物所在目录
//  2. 只保留 arm64-v8a（Demo 阶段减半构建时间；产品期再加）
//  3. **不用 NDK 编译任何 C/C++** —— native 全部来自 Rust 与 CI 产出的 .so。
//     但**仍然必须装 NDK**：见下方 `ndkVersion` 的说明。

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

val releaseStorePath = providers.environmentVariable("YAN_RELEASE_STORE_FILE").orNull
val releaseStorePassword = providers.environmentVariable("YAN_RELEASE_STORE_PASSWORD").orNull
val releaseKeyAlias = providers.environmentVariable("YAN_RELEASE_KEY_ALIAS").orNull
val releaseKeyPassword = providers.environmentVariable("YAN_RELEASE_KEY_PASSWORD").orNull

// 微信开放平台“移动应用”登录配置（不写入仓库）：
//   WECHAT_APP_ID    移动应用 AppID（公开标识，注入 BuildConfig 与 WXEntryActivity 回调 scheme）
//   WECHAT_RELAY_URL 中转服务基址（HTTPS，例如 https://relay.example.com），负责 code→openid；
//                    AppSecret 只存在中转服务，不进入 APK。
// 可用环境变量或 `-PWECHAT_APP_ID=... -PWECHAT_RELAY_URL=...` 注入；未配置时登录页显示明确的未配置提示。
val weChatAppId: String = (
    providers.environmentVariable("WECHAT_APP_ID").orNull
        ?: providers.gradleProperty("WECHAT_APP_ID").orNull
    )?.trim().orEmpty()
val weChatRelayUrl: String = (
    providers.environmentVariable("WECHAT_RELAY_URL").orNull
        ?: providers.gradleProperty("WECHAT_RELAY_URL").orNull
    )?.trim().orEmpty()
val weChatScheme = when {
    weChatAppId.isBlank() -> "wx"
    weChatAppId.startsWith("wx", ignoreCase = true) -> weChatAppId
    else -> "wx$weChatAppId"
}

android {
    namespace = "com.yanmusic.engine.demo"
    compileSdk = 35

    // ⚠️ 这里**不是**多余的：虽然本模块不编译任何 C/C++，但 AGP 的
    //    `:app:stripDebugDebugSymbols` 任务要用 NDK 里的 `llvm-strip`
    //    给 jniLibs 里的 .so 剥符号 —— 没装 NDK 该任务会失败。
    //
    //  ✦ 显式钉死版本，而不是让 AGP 用它自己的默认值：
    //    在此之前 ndkVersion 未声明 → AGP 用「AGP 内置默认版本」，
    //    而 CI 装的是 27.1.12297006（与 build-rust-bridge 一致）——
    //    **两者是否同一个版本，日志里查不到**，属于「复现性黑洞」。
    //    显式声明后，本地与 CI 才真正用同一个 NDK。
    ndkVersion = "27.1.12297006"

    defaultConfig {
        // v0.1.0 起冻结应用标识；旧 .demo 技术预发布不继承升级链。
        applicationId = "com.yanmusic.mobile"
        minSdk = 26          // AAudio 需要 26+；libmpv 的 AAudio 输出也要求 26+
        targetSdk = 35
        versionCode = 14
        versionName = "0.8.0-alpha.7"

        buildConfigField("String", "WECHAT_APP_ID", "\"$weChatAppId\"")
        buildConfigField("String", "WECHAT_RELAY_URL", "\"$weChatRelayUrl\"")
        manifestPlaceholders["wechatScheme"] = weChatScheme
    }

    signingConfigs {
        if (!releaseStorePath.isNullOrBlank()) {
            create("release") {
                storeFile = file(releaseStorePath)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    sourceSets {
        getByName("main") {
            // ── native 库来源 ──
            // v0.1.0 起实际播放使用 Android 系统 MediaPlayer，不再把 libmpv/Rust 桥打进发布包。
            // 原 yan-engine-* 与 CI 原生链路保留为实验实现，等真实设备验证后再决定是否启用。
            jniLibs.srcDirs("src/main/jniLibs")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        debug {
            isDebuggable = true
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
        // AGP 8 起 BuildConfig 默认不生成；「我的」页要显示版本号，故显式打开
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        // libmpv 的 .so 不要被压缩，否则加载失败
        jniLibs {
            // ⚠️ 这一行与 app/src/main/AndroidManifest.xml 的
            //    android:extractNativeLibs **强耦合**：
            //      useLegacyPackaging = false → AGP 写入 extractNativeLibs="false"
            //    若在 manifest 里显式声明 extractNativeLibs 会覆盖 AGP，
            //    二者不一致时 Gradle 会报警告（2026-10-04 实测）。
            //    因此 manifest 里刻意**不声明**该属性，由这里单点决定。
            //    要改就两处一起改。
            useLegacyPackaging = false
            keepDebugSymbols += "**/*.so"
        }
    }
}

dependencies {
    // Kotlin 标准库。KGP 2.x 起不再自动注入，必须显式声明，
    // 否则 `MpvEngine.kt` 里的 `buildString` / `coerceAtLeast` 等
    // 会在编译期报 unresolved reference。
    implementation("org.jetbrains.kotlin:kotlin-stdlib:2.1.0")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // 微信开放平台 OpenSDK：仅用于“拉起微信 App 授权登录”（SendAuth），不使用分享/支付。
    implementation("com.tencent.mm.opensdk:wechat-sdk-android:6.8.44")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    debugImplementation("androidx.compose.ui:ui-tooling")

    // 单元测试（Kotlin 侧接口逻辑，不需要 .so）
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test:2.1.0")
    testImplementation("org.json:json:20240303")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("org.robolectric:robolectric:4.14.1")
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// ── 便利任务：把 CI 下载的 tar.gz 解包到 prebuilt/ ──
// 用法：./gradlew unpackLibmpv -PlibmpvTarball=C:/path/to/libmpv-android-arm64-audio.tar.gz
tasks.register<Copy>("unpackLibmpv") {
    val tarball = providers.gradleProperty("libmpvTarball").orNull
    if (tarball != null) {
        val archive = file(tarball)
        if (archive.exists()) {
            from(zipTree(archive))
            into(layout.projectDirectory.dir("../prebuilt"))
        }
    }
    doFirst {
        if (tarball == null) {
            logger.lifecycle("提示：未指定 -PlibmpvTarball=... ，跳过解包")
        }
    }
}
