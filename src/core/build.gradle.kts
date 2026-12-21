plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.xiaota.core"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    // 引擎契约类型（AudioEngine / EngineStatus / TuningPreset…）随门面对外可见
    api(project(":engine"))

    // 音源套件（com.aurora06.source，MIT，见 THIRD_PARTY_NOTICES.md）需要的运行时
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // 最小播放链路：Media3 ExoPlayer 1.7.0（与云屿 484 同版本）
    implementation("androidx.media3:media3-exoplayer:1.7.0")
    implementation("androidx.media3:media3-common:1.7.0")

    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")

    // 本地 content:// / file:// 播放数据源仪测（无设备环境仅编译，连真机/模拟器时可执行）
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("junit:junit:4.13.2")
}
