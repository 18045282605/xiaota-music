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

// UI 线：设计系统（token / 玻璃三档 / 胶囊 / 迷你条）。
include(":ui")
// 音源 + 最小播放链路（Media3 ExoPlayer 1.7.0）+ 引擎门面与联调用 FakeEngine。
include(":core")
// 引擎入口组件（音效开关 / 预设选择）与调音工作台骨架。
include(":feature")
// 车机壳：导航 + 四个页面 + 迷你条。
include(":app")
