// 版本与云屿 484 已验证工具链一致（AGP 8.7.3 / Kotlin 2.0.21 / Gradle 8.9 / JDK 17）。
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("com.android.library") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.0.21" apply false
    // Compose 编译器随 Kotlin 2.0 独立发布，版本必须与 Kotlin 一致。
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}
