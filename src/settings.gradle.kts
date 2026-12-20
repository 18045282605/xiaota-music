pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "xiaota-music"

// 声学引擎线负责 :engine。
// UI / 播放核心线新增 :app / :core / :ui / :feature 时在这里 include（见 docs/引擎契约_v1.md §2）。
include(":engine")

// UI 线：车机壳与设计系统 v0（M3 先行，播放核心/数据层后续按需加入 :core / :feature）。
include(":ui")
// 音源 + 最小播放链路（Media3 ExoPlayer 1.7.0）；不依赖 :engine。
include(":core")
include(":app")
