# :engine 声学引擎

对外契约见 `docs/引擎契约_v1.md`；分工与修订见 `docs/裁决_20261220.md`。

- 包名：`com.xiaota.engine`（Android library，minSdk 26 / compileSdk 35）
- `api/`：公开契约（`EngineSpec` / `AudioEngine` / `TuningPreset` / `EngineStatus` / `MeterSnapshot` / `GuardReport` / `SelfTestReport`）
- `core/`：纯 JVM 可测的 DSP 与协议（`ThreeDaProtocol` / `ThreeDaPacketizer` / `Biquad` / `Lr24Crossover` / `ChannelProcessor` / `LoudnessMeter` / `CurveGuard` / `CompensationWeights`）
- `android/`（M1b 待建）：AudioTrack 3DA sink / 2ch 回退 / Media3 `AudioSink` / 路由状态机 / `EngineRenderersFactory`
- `factory/`（M1b 待建）：原厂 `com.huawei.hmsauto.audiocontrol` 反射与快照恢复
- `diagnostics/`（M1b 待建）：selfTest / 诊断 JSON

## 已完成（M1a）

| 能力 | 文件 | 单测 |
|---|---|---|
| 3DA16 协议与打包器（44,472 B、TPDF、尾包、反压） | `core/ThreeDaProtocol.kt`、`core/ThreeDaPacketizer.kt` | `ThreeDaPacketizerTest` |
| RBJ Biquad / LR24 | `core/Biquad.kt` | `BiquadTest`（vs Python <1e-4 dB） |
| 单通道处理条（增益/PEQ/延时/极性/静音） | `core/ChannelProcessor.kt` | `ChannelProcessorTest` |
| BS.1770-4 响度 + 真峰值 | `core/LoudnessMeter.kt` | `LoudnessMeterTest`（−20 dBFS 立体声 −20.0 ±0.1 LUFS） |
| 三道守卫 + 随速/音量权重 | `core/CurveGuard.kt` | `CurveGuardTest` |
| TuningPreset JSON（schemaVersion=1） | `api/EngineModels.kt` | `PresetJsonTest` |

## 构建 / 单测

```bash
cd src
export JAVA_HOME=/home/user/tools/jdk17
gradle :engine:testDebugUnitTest --no-daemon
```

## 迁移来源

云屿 484（已验证真车）只读参考：`/home/user/Doubao/chats/38458940871997186/cloudisle/app/src/main/java/com/cloudisle/music/audio/`
（M1b 迁入 `CockpitDspEngine` / `Avtr3daAudioSink` / `AudioRouteController` / `AvtrDspSink` / `OriginalSound`）。
