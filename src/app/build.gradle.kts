plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

/** 构建时从 git HEAD 读取短 commit，写入 BuildConfig.GIT_COMMIT 供包内版本页复核。 */
fun gitCommitHash(): String = try {
    val process = ProcessBuilder("git", "rev-parse", "--short=7", "HEAD")
        .directory(rootProject.projectDir)
        .redirectErrorStream(true)
        .start()
    val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
    process.waitFor()
    output.ifBlank { "unknown" }
} catch (_: Exception) {
    "unknown"
}

android {
    namespace = "com.xiaota.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.xiaota.aurora06"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "0.2.8"
        buildConfigField("String", "GIT_COMMIT", "\"${gitCommitHash()}\"")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        // Robolectric + Compose UI 测试/截图需要 Android 资源与 debug 清单
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    // UI 线内部依赖：app → ui + core（音源 / 播放 / 引擎门面）+ feature（调音工作台与引擎入口）
    implementation(project(":ui"))
    implementation(project(":core"))
    implementation(project(":feature"))
    // 引擎契约类型（EngineSpec / EngineStatus…），仅用于展示与调用点
    implementation(project(":engine"))

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")

    debugImplementation("androidx.compose.ui:ui-tooling")
    // Compose UI 测试（Robolectric 在 JVM 渲染；ui-test-manifest 仅 debug 清单提供 ComponentActivity）
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    // 登录二维码渲染：仅 zxing core（约 0.6 MB，Apache-2.0），纯 Java 编码，不引图片加载库
    implementation("com.google.zxing:core:3.5.3")

    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
    testImplementation(platform("androidx.compose:compose-bom:2024.10.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("org.robolectric:robolectric:4.13")
}
