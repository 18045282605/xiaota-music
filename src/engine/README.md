# :engine 声学引擎

对外契约见 `docs/引擎契约_v1.md`（当前 v1.1，`API_VERSION = 2`）；分工与修订见 `docs/裁决_20261220.md`。

- 包名：`com.xiaota.engine`（Android library，minSdk 26 / compileSdk 35）
- `api/`：公开契约（`EngineSpec` / `AudioEngine` / `EngineCallbacks` / `TuningPreset` / `EngineStatus` / `MeterSnapshot` / `GuardReport` / `SelfTestReport`）
- `core/`：纯 JVM 可测的 DSP 与协议（`ThreeDaProtocol` / `ThreeDaPacketizer` / `Biquad` / `Lr24Crossover` / `ChannelProcessor` / `LoudnessMeter` / `CurveGuard` / `CompensationWeights` / `PresetGuard` / `PcmInputProcessor` / `StereoRenderPipeline`）
- `android/`：`EngineImpl`（2ch 真实输出）、`AudioOutput`（AudioTrack PCM16 直出）、`EngineAudioSink` + `EngineRenderersFactory`（Media3 2ch 接入）；3DA 12ch sink / 原厂 pin/restore 待后续
- `factory/`（待建，3DA 12ch 阶段）：原厂 `com.huawei.hmsauto.audiocontrol` 反射与快照恢复
- `diagnostics/`（待建，3DA 12ch 阶段）：selfTest / 诊断 JSON（2ch 自检已由 `EngineImpl.selfTest()` 提供）

## 已完成（M1a + 契约 v1.1）

| 能力 | 文件 | 单测 |
|---|---|---|
| 3DA16 协议与打包器（44,472 B、TPDF、尾包、反压） | `core/ThreeDaProtocol.kt`、`core/ThreeDaPacketizer.kt` | `ThreeDaPacketizerTest` |
| RBJ Biquad / LR24 | `core/Biquad.kt` | `BiquadTest`（vs Python <1e-4 dB） |
| 单通道处理条（增益/PEQ/延时/极性/静音） | `core/ChannelProcessor.kt` | `ChannelProcessorTest` |
| BS.1770-4 响度 + 真峰值 | `core/LoudnessMeter.kt` | `LoudnessMeterTest`（−20 dBFS 立体声 −20.0 ±0.1 LUFS） |
| 三道守卫 + 随速/音量权重 | `core/CurveGuard.kt` | `CurveGuardTest` |
| TuningPreset JSON（schemaVersion=1） | `api/EngineModels.kt` | `PresetJsonTest` |
| 回调注册 `EngineCallbacks` / `setCallbacks`（向后兼容）、`EngineMode.HYBRID` 默认 | `api/AudioEngine.kt`、`api/EngineModels.kt` | `EngineContractV11Test` |
| `EngineImpl` 骨架（签名/生命周期/2ch 虚拟输出/3DA 明确失败/回调/诊断 JSON） | `android/EngineImpl.kt` | `EngineImplTest` |

## 已完成（M1b-2ch-render，2026-12-20）

| 能力 | 文件 | 单测 |
|---|---|---|
| 2ch 实时渲染流水线：PCM16/float/24bit/32bit + 1–8ch + 任意采样率 → 48k → `ChannelProcessor` L/R → 10 ms 预设淡入淡出 + 130 ms 主音量数字衰减 → `LoudnessMeter` → TPDF → PCM16 | `core/StereoRenderPipeline.kt`、`core/PcmInputProcessor.kt` | `StereoRenderPipelineTest` |
| 预设三道守卫接入：逐通道求和 `CurveGuard.report`，超限按曲线域逐次减半回缩，返回最终 `GuardReport` | `core/PresetGuard.kt`、`core/CurveGuard.kt` | `PresetGuardTest` |
| 2ch AudioTrack 直出：48 kHz / PCM16 / STEREO，`AudioTrack.volume` 恒 1.0f；`open(STEREO_2CH)` 建轨、`submitPcm` 直推、v1.1 回调、真实 meter/status 计数 | `android/AudioOutput.kt`、`android/EngineImpl.kt` | `EngineImplTest`、`EngineImpl2chTest` |
| 自检按路由判定：2ch 就绪（含 3DA 失败后回退/运行期回退）`passed=true` 且 `degraded/degradedReason` 标注降级原因；仅 12ch/3DA 未就绪/失败或 2ch 建轨失败 `passed=false`；启动回退保留 `fallbackReason` 并随 `onRouteChanged` 透出 | `api/EngineModels.kt`、`api/AudioEngine.kt`、`android/EngineImpl.kt` | `EngineImplTest`、`EngineContractV11Test` |
| Media3 2ch `AudioSink` + `EngineRenderersFactory`：非阻塞写/反压续写不重跑 DSP、`getCurrentPositionUs`（已写帧 + 单调时钟）、本地文件解码接入 | `android/EngineAudioSink.kt`、`android/EngineRenderersFactory.kt` | `EngineAudioSinkTest`（含本地 WAV 读取播放） |

### 2ch 本地文件播放接法

引擎线不改 UI/播放核心；播放核心把 ExoPlayer 的默认 factory 换成本模块工厂即可把本地文件解码后的 PCM 送进 2ch 引擎：

```kotlin
val player = ExoPlayer.Builder(context, EngineRenderersFactory(context)).build()
player.setMediaItem(MediaItem.fromUri(Uri.fromFile(File("/sdcard/Music/demo.flac"))))
player.prepare()
player.play()
```

`EngineAudioSink` 支持 PCM16/float/24bit/32bit、1–8 通道、任意采样率（内部重采样到 48 kHz），输出固定 2ch PCM16 AudioTrack；`EngineImpl.setMasterVolume` / `EngineAudioSink.setVolume` 只做末级数字衰减（130 ms raised-cosine），不调用 `AudioTrack.setVolume`（仅建轨时置 1.0f）。

## 构建 / 单测

```bash
cd src
export JAVA_HOME=/path/to/jdk17
gradle :engine:testDebugUnitTest --no-daemon
```

## 迁移来源

云屿 484（已验证真车）只读参考：`/home/user/Doubao/chats/38458940871997186/cloudisle/app/src/main/java/com/cloudisle/music/audio/`
（M1b 迁入 `CockpitDspEngine` / `Avtr3daAudioSink` / `AudioRouteController` / `AvtrDspSink` / `OriginalSound`）。

## 尚未覆盖（M1b-2ch-render 边界）

- 12ch / 3DA16 真车直出、`Avtr3daAudioSink` / `RoutingAudioSink` 自动切换与运行期看门狗回退、原厂 `pin/restore`（`open(THREE_DA_12CH)` 仍明确失败）。
- 2ch 路径未接主 limiter / 分频 / 上混 / 随速补偿；仅保留限幅钳位与 TPDF dither。
- 无真机/模拟器：AudioTrack 真实出声、ExoPlayer 真实解码本地文件、切歌/seek/通话态/长稳未实机验证（JVM 单测用 Fake/Virtual 输出与本地 WAV PCM 验证链路；APK 可构建）。
