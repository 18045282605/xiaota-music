import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

/**
 * release 签名解析结果。
 * 配置缺失或异常时只在 release 打包/签名任务上给出可读错误，不影响 debug 与 lint。
 */
data class ReleaseSigningResult(
    val storeFile: File?,
    val storePassword: String?,
    val keyAlias: String?,
    val keyPassword: String?,
    val errors: List<String>,
) {
    val isReady: Boolean get() = errors.isEmpty() && storeFile != null
}

/**
 * 读取 release 签名配置。
 * 优先级：环境变量（非空）> Gradle 根目录下的 keystore.properties 同名字段。
 * 相对路径以 Gradle 根目录（src/）为基准解析。
 */
fun resolveReleaseSigning(
    rootDir: File,
    propertiesFile: File = File(rootDir, "keystore.properties"),
): ReleaseSigningResult {
    val properties = Properties()
    val errors = mutableListOf<String>()
    if (propertiesFile.exists()) {
        if (!propertiesFile.isFile) {
            errors += "签名配置路径不是普通文件：${propertiesFile.path}"
        } else {
            try {
                propertiesFile.inputStream().use { properties.load(it) }
            } catch (e: Exception) {
                errors += "无法读取签名配置 ${propertiesFile.path}：${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    fun env(name: String): String? = System.getenv(name)?.takeIf { it.isNotBlank() }
    fun value(key: String, envName: String): String? =
        env(envName) ?: properties.getProperty(key)?.takeIf { it.isNotBlank() }

    val storeFileRaw = value("storeFile", "RELEASE_STORE_FILE")
    val storePassword = value("storePassword", "RELEASE_STORE_PASSWORD")
    val keyAlias = value("keyAlias", "RELEASE_KEY_ALIAS")
    val keyPassword = value("keyPassword", "RELEASE_KEY_PASSWORD")

    val missing = buildList {
        if (storeFileRaw == null) add("storeFile / RELEASE_STORE_FILE")
        if (storePassword == null) add("storePassword / RELEASE_STORE_PASSWORD")
        if (keyAlias == null) add("keyAlias / RELEASE_KEY_ALIAS")
        if (keyPassword == null) add("keyPassword / RELEASE_KEY_PASSWORD")
    }
    if (missing.isNotEmpty()) {
        errors += "缺少签名配置项：${missing.joinToString("、")}"
    }

    val storeFile = storeFileRaw?.let { raw ->
        val file = File(raw)
        (if (file.isAbsolute) file else File(rootDir, raw)).absoluteFile.normalize()
    }
    if (storeFile != null && !storeFile.isFile) {
        errors += "keystore 文件不存在或不是普通文件：${storeFile.path}"
    }

    return ReleaseSigningResult(
        storeFile = storeFile?.takeIf { it.isFile },
        storePassword = storePassword,
        keyAlias = keyAlias,
        keyPassword = keyPassword,
        errors = errors,
    )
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

val releaseSigning = resolveReleaseSigning(rootProject.projectDir)
val releaseSigningTaskPattern = Regex("^(assemble|bundle|package|install|sign|validateSigning).*Release.*$")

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

    signingConfigs {
        if (releaseSigning.isReady) {
            create("release") {
                storeFile = releaseSigning.storeFile
                storePassword = releaseSigning.storePassword
                keyAlias = releaseSigning.keyAlias
                keyPassword = releaseSigning.keyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (releaseSigning.isReady) {
                signingConfig = signingConfigs.getByName("release")
            }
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

// 只有真正执行 :app 的 release 打包/签名任务时才校验签名配置，debug / lint 不受影响。
gradle.taskGraph.whenReady {
    val needsReleaseSigning = allTasks.any { task ->
        task.project.path == ":app" && releaseSigningTaskPattern.matches(task.name)
    }
    if (needsReleaseSigning && !releaseSigning.isReady) {
        val propertiesPath = rootProject.file("keystore.properties").path
        throw GradleException(
            buildString {
                appendLine("无法执行 release 构建：缺少可用的 release 签名配置。")
                releaseSigning.errors.forEach { appendLine("  - $it") }
                appendLine("  已检查配置文件：$propertiesPath（不存在时可用环境变量提供）")
                appendLine("  本地配置：参考 docs/发布签名说明_v1.md 创建 src/keystore.properties（已在 .gitignore，请勿提交）。")
                appendLine("  CI 配置：设置环境变量 RELEASE_STORE_FILE / RELEASE_STORE_PASSWORD / RELEASE_KEY_ALIAS / RELEASE_KEY_PASSWORD（环境变量优先于 properties）。")
                append("  debug 与 lint 构建不受影响；keystore 与密码严禁提交到仓库。")
            }
        )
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
