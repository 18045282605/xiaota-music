plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.xiaota.globaleffectpoc"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.xiaota.globaleffectpoc"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0-poc"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

// 只用 Android Framework API + Kotlin stdlib，不引 AndroidX / Compose，保持最小可审计。
dependencies {
}
