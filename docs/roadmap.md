# 小塔音乐 · 路线图

> 每个阶段写清：目标、验收标准、交付物路径、负责线。
> 责任线：**引擎线**＝声学引擎（本对话）；**UI 线**＝Compose 壳 / 播放核心 / 音源（兄弟对话）。
> 详细分工见 `docs/裁决_20261220.md`，接口契约见 `docs/引擎契约_v1.md`。

## 立项信息（2026-12-20 已补）

- **项目定位**：阿维塔 06 车机音乐播放器 + 调音工作台（内部代号 AURORA-06）
- **方案**：`docs/AURORA-06_总体方案_v1.0.md`（评审通过；修订见 `docs/裁决_20261220.md`）
- **目标设备 / 分辨率**：阿维塔 06 ICHU3200E16-ADV，Android 12 / API 31，user 12，无 root；2560×1440 @ 2.6625；25 喇叭 7.1.4
- **技术栈**：
  - 语言 / UI：Kotlin 2.0.21 + Jetpack Compose（Material3 + 自建 token）
  - 播放核心：AndroidX Media3 / ExoPlayer 1.7.0（单实例、统一 Provider 队列、MediaSession）
  - 声学引擎：`:engine` Android library（Kotlin 实时 DSP 基线，纯核心 JVM 可测）；C++ NDK 内核为可选性能替换，保持同一 API
  - 数据：Room + DataStore；JSON 用 kotlinx.serialization 1.7.3
  - 离线求解：Python（numpy/scipy）→ `tools/tuning-solver`
  - 构建：Gradle 8.9 / AGP 8.7.3 / JDK 17 / compileSdk 35 / minSdk 26；源码根 `src/`；仓库不提交 gradlew，用系统 gradle 8.9（`cd src && gradle :engine:testDebugUnitTest --no-daemon`）
  - 输出：12ch 3DA16 直出（`bus10_3da_out`，44,472 B 包）+ 2ch 立体声回退
- **外接依赖**：Media3（Apache-2.0）；QsMusic / QsmCore（MIT，合入前复核 LICENSE 与依赖）；**不引入** ffmpeg-kit（GPLv3）进新主体（见裁决修订 2）
- **仓库结构**：`src/engine`（引擎线）；`src/app / core / ui / feature`（UI 线，已建并在 `src/settings.gradle.kts` include）；契约 `docs/引擎契约_v1.md`

## 状态口径（2026-12-20，main `ee007cb`）

以代码为准：`:engine` **76 项**单测、`:core` **6 项**单测（`:ui/:feature/:app` 暂无单测）。下表“完成”＝代码进 main 且单测通过；“已进 main”＝代码合入但未做视觉 / 实车验收；“未实现”＝代码里没有对应能力。

## 里程碑

| 阶段 | 内容 | 验收标准 | 交付物 | 负责线 | 状态 |
|---|---|---|---|---|---|
| M0 | 方案冻结 + 仓库骨架 | 方案归档、评审通过、依赖白名单（无 AGPL/GPL 进新主体） | `README.md`、`.gitignore`、`docs/AURORA-06_总体方案_v1.0.md`、`docs/裁决_20261220.md` | 两线 | 完成（2026-12-20） |
| M1a | 引擎核心（纯逻辑 + 测试向量） | `:engine:testDebugUnitTest` 全绿：3DA 包头金标准 / 44,472 B 包、Biquad vs Python <1e-4 dB、BS.1770-4 <0.1 LUFS、三道守卫、Preset JSON | `src/engine/**/api + core`、`docs/引擎契约_v1.md` | 引擎线 | 完成（2026-12-20；`:engine` 76 项单测全过，含 M1b 增量） |
| M1b | 引擎 Android 桥接 | 平板：2ch fallback 可播、sink 反压单测；3DA 缺失时自检明确失败；Media3 `EngineRenderersFactory` 可接 ExoPlayer | `src/engine/**/android + factory + diagnostics`、`EngineImpl` | 引擎线 | **M1b-2ch 完成**（AudioTrack 2ch 直出 + Media3 sink/factory + 自检按路由判定；JVM 验证未实机）；**3DA 12ch 未实现**（`open(THREE_DA_12CH)` 明确失败），12 路 DSP 链 / 原厂 pin-restore 未做 |
| M1c | M1 真车验收 | `docs/引擎_真车验收清单_v1.md` 第一节全过（150 包自检、12ch 回采、30 min、回退、原厂叠加） | 验收记录（`docs/measurements/`） | 引擎线 | 未开始（阻塞：3DA 12ch 未实现，新引擎 8 组硬门槛无实车证据；2026-12-20 实车记录属云屿 484） |
| M2 | 播放核心与统一音源 | 三音源统一搜索/队列/切源不重建 ExoPlayer、切源保进度、失败 2 s 回退、MediaSession/媒体键、含 QQ 104009 预检回滚语义 | `src/core/**`、`src/app` 播放服务 | UI 线（播放核心） | 进行中（`:core` 三音源搜索/解析/播放 + 跨源兜底 + QQ 104009 熔断已落地，6 单测；MediaSession/媒体键、切源保进度、2 s 失败回退未实现） |
| M2.2 | 视觉底座预研（`docs/借鉴_MELUNE交互拆解_v1.md`） | 双栏播放页、OLED/浅色 token、玻璃三档（默认关）、行级歌词、路由胶囊、迷你播放条；行车降级生效 | `src/ui/**`、`src/app/**` | UI 线 | 已进 main（2026-12-20）；未做 2560×1440 截图回归与实车验收 |
| M3 | 新 UI 壳与歌词 | 2560×1440 安全区无溢出、≤350 ms 转场、横屏双栏歌词、行车降级、玻璃档位可关 | `src/app/**`、`src/ui/**`、`src/feature/**`（player/library/settings） | UI 线 | 进行中（四页壳 + 横屏双栏 + 行级歌词 + 行车降级 + 玻璃档位已落代码；溢出/转场/实车验收未做） |
| M4 | 调音工作台与求解器 | 12 通道条/总览/自动调音/A-B/测量/预设导入导出；Python 求解器（主动集 + λ=0.3 + 三守卫 + 三档 + 曲线域回缩）与现有脚本一致 | `tools/tuning-solver/**`（引擎线）、`src/feature/tuning/**`（UI 线） | 两线 | 骨架（`src/feature/tuning` 工作台：预设 / 自检 / 12ch 只读 / 16ch 置灰；`tools/tuning-solver` 求解器未实现） |
| M5 | 系统集成与实车校准 | 原厂叠加验证、25 喇叭→12 通道映射、逐座位测量、热/电/长稳 | 映射表、全车实测报告 | 两线 | 未开始 |
| M6 | 切换与收尾 | 新 App 设为主用、云屿 484 保留回退、清理临时 APK（保留 `directinstallhdb.dex`）、手册与许可证页 | 使用手册、许可证清单 | 两线 | 未开始 |

## 当前迭代（M1b 收官 → M1c 真车）

- [x] M1a：`EngineSpec` / `AudioEngine` / `TuningPreset`（schemaVersion=1）/ `EngineStatus` / `MeterSnapshot` / `GuardReport` / `SelfTestReport`
- [x] M1a：`ThreeDaProtocol` / `ThreeDaPacketizer`（44,472 B 金标准 + TPDF + 尾包 + 反压）
- [x] M1a：`Biquad`（PK/LS/HS/HP/LP）+ `Lr24Crossover`、`ChannelProcessor`、`LoudnessMeter`、`CurveGuard`
- [x] M1b-2ch：`EngineAudioSink`（Media3 非阻塞 + 反压续写）/ `EngineRenderersFactory` / AudioTrack PCM16 2ch 直出 / `StereoRenderPipeline`
- [x] M1b-2ch：`selfTest()` 按路由判定（2ch 合法回退 `degraded`，3DA 失败 `passed=false`）
- [ ] M1b：`Avtr3daAudioSink` / `RoutingAudioSink` / 3DA 12ch 直出（当前 `open(THREE_DA_12CH)` 明确失败）
- [ ] M1b：12 路完整 DSP 链（重采样、渲染/上混、布局/低音管理、限幅、10 ms 热切换）
- [ ] M1b：原厂反射封装、快照/恢复、诊断 JSON
- [ ] M1c：真车验收（见 `docs/引擎_真车验收清单_v1.md`；新引擎 3DA 项尚无实车证据）
