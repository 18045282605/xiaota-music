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
