// 独立 PoC 工程：不接入 src/ 主工程，不依赖 :engine / :app（主线构建不受影响）。
// 版本与仓库一致：AGP 8.7.3 / Kotlin 2.0.21 / Gradle 8.9 / JDK 17。
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
}
