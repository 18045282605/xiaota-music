plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.xiaota.feature"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // 设计系统（token / 玻璃 / 胶囊）对外可见：feature 的 Composable 参数用到 ui 类型
    api(project(":ui"))
    // 音源 + 播放 + 引擎门面
    implementation(project(":core"))
    // 引擎契约类型随 EngineUiState 对外暴露
    api(project(":engine"))

    debugImplementation("androidx.compose.ui:ui-tooling")
}
