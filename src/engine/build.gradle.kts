plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.xiaota.engine"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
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
    // 仅数据结构 JSON（TuningPreset / 诊断导出）；实时链不依赖任何第三方库。
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    // M1b（Android 桥接）再加入 Media3 1.7.0（与云屿 484 同版本）：
    //   implementation("androidx.media3:media3-exoplayer:1.7.0")
    //   implementation("androidx.media3:media3-common:1.7.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
}
