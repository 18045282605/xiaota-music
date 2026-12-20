# src

小塔音乐 Gradle 工程根（不是单个模块）。技术栈见 `docs/roadmap.md`，接口契约见 `docs/引擎契约_v1.md`。

- 语言 / 框架：Kotlin 2.0.21 + Android Gradle Plugin 8.7.3（Gradle 8.9 / compileSdk 35 / minSdk 26 / JDK 17）
- 模块：`:engine`（声学引擎，引擎线）；`:core`（音源 + 播放核心）、`:ui`（设计系统）、`:feature`（引擎入口 + 调音工作台骨架）、`:app`（车机壳）（UI 线，已建并在 `settings.gradle.kts` include）
- 构建命令（本机无 gradle wrapper jar 时用系统 gradle 8.9/8.13 同口径；或先 `gradle wrapper` 生成）：
  ```bash
  export JAVA_HOME=/home/user/tools/jdk17
  gradle :engine:testDebugUnitTest --no-daemon
  ```
- 入口文件：`engine/src/main/java/com/xiaota/engine/api/AudioEngine.kt`（对外契约）
- 依赖说明：仅 `kotlinx-serialization-json:1.7.3`（测试 junit 4.13.2）；Media3 1.7.0 在 M1b 引入；**不引入** ffmpeg-kit（GPLv3）。
- 本地配置：`local.properties` 写 `sdk.dir=...`（已在 `.gitignore`，不入库）
- 依赖方向：`app / core / feature / ui → engine`；`engine` 不反向依赖。
