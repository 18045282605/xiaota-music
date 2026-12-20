# :engine 声学引擎

对外契约见 `docs/引擎契约_v1.md`（当前 v1.3，`API_VERSION = 3`；v1.2 增补公开预设字段，v1.3 为 16ch 内部母线与实车结论文档增补）；分工与修订见 `docs/裁决_20261220.md`。

- 包名：`com.xiaota.engine`（Android library，minSdk 26 / compileSdk 35）
- `api/`：公开契约（`EngineSpec` / `AudioEngine` / `EngineCallbacks` / `TuningPreset` / `EngineStatus` / `MeterSnapshot` / `GuardReport` / `SelfTestReport`）
- `core/`：纯 JVM 可测的 DSP 与协议（`ThreeDaProtocol` / `ThreeDaPacketizer` / `Biquad` / `Lr24Crossover` / `ChannelProcessor` / `LoudnessMeter` / `CurveGuard` / `CompensationWeights` / `PresetGuard` / `PcmInputProcessor` / `StereoRenderPipeline` / `ThreeDaRenderPipeline` / `MasterLimiter`）
- `android/`：`EngineImpl`（2ch / 12ch 3DA 真实输出）、`AudioOutput` / `ThreeDaOutput`（AudioTrack PCM16 2ch 与 3DA 12ch 直出）、`EngineAudioSink` / `Avtr3daAudioSink` / `RoutingAudioSink` + `EngineRenderersFactory`（Media3 2ch ↔ 3DA 路由接入）；原厂 pin/restore 不在本线
- `factory/`（待建，原厂集成线）：原厂 `com.huawei.hmsauto.audiocontrol` 反射与快照恢复；原厂不会自动恢复，需要 dirty journal 启动恢复
- `diagnostics/`（待建）：独立 selfTest / 诊断 JSON（当前最小诊断在 `EngineImpl`）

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
| 预设三道守卫接入：逐通道 PEQ + 生效 AutoEQ 层（按 `amount` 缩放、与通道合成）过 `CurveGuard`，超限按曲线域回缩；`cap_modal` 支持可选 `baselineModalDb`（`max(7.0, baseline+0.5)`，未传绝对 7.0），模态回缩只削 90.3/118.3/149.1 Hz ±0.35 oct 窗口内正增益 | `core/PresetGuard.kt`、`core/CurveGuard.kt` | `PresetGuardTest`、`CurveGuardTest` |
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

## 已完成（M1c-12ch-sink，2026-12-20）

| 能力 | 文件 | 单测 |
|---|---|---|
| 3DA 12ch 真实输出：按 `AudioDeviceInfo.address` 含 `bus10_3da_out` 选设备（不写死 dev id）；ENC=1001 / 48000 / mask `0x000B58FC` / 12ch，buffer 6 包（266,832 B）；`AudioTrack.volume` 恒 1.0f；建轨日志记录 request/actual mask 与路由设备（HAL 实际 `0x0002d63f` 为 12 bit，不改协议） | `android/ThreeDaOutput.kt`、`android/AudioOutput.kt` | `ThreeDaDeviceSelectorTest`、`EngineImpl3daTest` |
| 12ch 渲染流水线：输入 PCM → 48 kHz 立体声 → FL/FR `ChannelProcessor` → 10 ms 预设淡变 + 130 ms 主音量数字衰减 → `LoudnessMeter` → 12ch double（其余 10 通道暂置 0，待 12 路 DSP/上混） | `core/ThreeDaRenderPipeline.kt` | `ThreeDaCoreTest` |
| 打包参数可配置：`metaFrames`（N，默认 826）/`payloadFrames`（默认 1024）/`channels`（默认 12）/`dither`/`seed`，默认输出逐位保持 44,472 B 金标准 | `core/ThreeDaProtocol.kt`、`core/ThreeDaPacketizer.kt` | `ThreeDaCoreTest`、`ThreeDaPacketizerTest` |
| `Avtr3daAudioSink`：Media3 12ch `AudioSink`，`ThreeDaPacketizer` 组包 + 非阻塞写 + 反压续写不重跑 DSP；看门狗仅 `playing` 计时，>6 s 抛 `WriteException(-101)`，`play()/pause()` 清零 | `android/Avtr3daAudioSink.kt` | `Avtr3daAudioSinkTest` |
| `RoutingAudioSink` + `EngineRenderersFactory`：AUTO 优先 3DA，设备缺失/建轨失败回退 2ch 并锁本次进程；`routeSet` 只写偏好，sink 仅在 `configure` 选路（需 reconfigure/reload）；显式 `setRoutingMode(THREE_DA/STEREO_2CH)` 清 `failedThisBoot`；运行期写失败/看门狗自动切 2ch，依次触发 `onRouteChanged`、`onFallbackResync(positionUs)` | `android/RoutingAudioSink.kt`、`android/EngineRenderersFactory.kt` | `RoutingAudioSinkTest` |
| `EngineImpl.open(THREE_DA_12CH)` 真实路径：`submitPcm` 经 12ch 流水线 + 打包器写 44,472 B 包；打开失败仍返回 false 并锁本次进程 2ch；`applyPreset` 守卫逻辑不变；运行期写失败锁 2ch、重建 2ch 输出并回调；3DA `selfTest` 写 150 包静音并统计 underrun/短写 | `android/EngineImpl.kt` | `EngineImpl3daTest`、`EngineImplTest` |

## 已完成（M1b-12ch-dsp-chain，2026-12-20）

| 能力 | 文件 | 单测 |
|---|---|---|
| 12 路 DSP 链：全局 preamp → AutoEQ 独立层（独立 preamp/bands/amount，`preampDb` 与 bands 同乘 `amount`，`amount=0` 逐位旁路；`strategy` 为 `AutoEqStrategy` 枚举 exact/natural/grid 默认 natural，兼容旧字符串解析）→ 2→12 上混（`off` 默认直通；`safe` 展开 FL/FR/FC/LFE/BL/BR/SL/SR，`heightMode=decorrelated` 按 496 mode3 2–6 kHz −16 dB 派生顶置 4 路）→ LR24 分频（主通道 HP `hpHz` / LFE LP `lpHz` / 可选 `satellitesLpHz`，60..200 Hz 夹紧）→ 12 路 `ChannelProcessor`（逐通道增益/PEQ/延时/极性/静音）→ 12 路联动主 limiter（`limiter.thresholdDb`，零延迟峰值检测 + 60 ms release）→ 12 路 `LoudnessMeter` | `core/ThreeDaRenderPipeline.kt`、`core/MasterLimiter.kt` | `ThreeDaDspTest`、`ThreeDaCoreTest`、`EngineImpl3daTest` |
| 契约 v1.2：`TuningPreset` 增补 `preampDb` / `limiter.thresholdDb` / `autoEq`（`strategy` 为 `AutoEqStrategy` 枚举，默认 natural，兼容旧字符串解析） / `vocalRider`（v1 仅 enabled/amount 透传，不影响音频）；默认值向后兼容，`schemaVersion=1`，`API_VERSION=3`（两者分层语义见契约 §4.1）；`PresetGuard` 覆盖生效 AutoEQ 层（按 `amount` 缩放后与通道 PEQ 合成过守卫）；`CurveGuard` 的 `cap_modal` 支持可选 `baselineModalDb`（`max(7.0, baseline+0.5)`，未传绝对 7.0），只削保护窗内正增益；`EngineImpl.applyPreset` 下发完整预设到 3DA 12ch 流水线，`meter()` 读回 12 路 | `api/EngineModels.kt`、`core/PresetGuard.kt`、`core/CurveGuard.kt`、`android/EngineImpl.kt`、`docs/引擎契约_v1.md`、`docs/引擎_契约变更评审_v1.2.md` | `PresetJsonTest`、`PresetGuardTest`、`CurveGuardTest`、`EngineContractV11Test` |

## 构建 / 单测

```bash
cd src
export JAVA_HOME=/path/to/jdk17
gradle :engine:testDebugUnitTest --no-daemon
```

## 迁移来源

以 **云屿 496** 为当前迁移基线（`docs/云屿496_移交说明_v1.md`；484 真车结论与验收不撤销，但不再把 484 当作最终基线）。云屿工程只读参考：`/home/user/Doubao/chats/38458940871997186/cloudisle/app/src/main/java/com/cloudisle/music/audio/`
（M1b/M1c 迁入 `CockpitDspEngine` / `Avtr3daAudioSink` / `ThreeDaPacketizer` / `AudioRouteController` / `AvtrDspSink` / `OriginalSound`）。

## 尚未覆盖（M1b-12ch-dsp-chain 边界）

- `vocalRider` v1 仅契约/JSON 透传、不影响音频（实时算法未做）；`autoEq.strategy` 默认档待 496 源码最终确认；`CurveGuard` 的 `cap_modal` 相对口径已支持可选 `baselineModalDb`（未传保持绝对 7.0，调用方需传同一基线启用 rel）；随速补偿未接入；主 limiter 为零延迟前馈（无 5 ms 前瞻）；`lfeLpHz` 保留给离散 LFE 输入；>2ch 源仍先下混 2ch 再上混；2ch 回退链未消费新全局字段。
- 真车未验证：**真车出声仍待 probe18**（各通道单音/扫频外采确认 12ch→25 喇叭映射、metadata 最小集、buffer 节奏；N 是否固定 826、尾部 195 帧处理未确认）；150 包/12ch 回采未做过（仅有云屿 484/496 基线的 66 包/122,298 帧/2.55 s、underruns=0、-101 旁证）；无合法包样本与 sha；12ch 采集通路未验证；`bus10_3da_out` 实车选路与 AudioTrack 建轨未实机验证。
- 通话态（`MODE_IN_CALL`）无真车数据：本增量未做通话瞬态回退/日志采集，不下可靠性结论。
- 原厂 `pin/restore` 不在本线：原厂不会自动恢复，需原厂集成线做 dirty journal 启动恢复；`factory/` 未建。
- 无真机/模拟器：切歌/seek/长稳、ExoPlayer 真实解码本地文件走 3DA 路由未实机验证（JVM 单测用 Fake 输出验证组包/反压/看门狗/回退）。

## 已完成（M1d / 16ch 内部母线离线内核，2026-12-20，分支 `feat/16ch-internal-bus-v2`，基线 `feat/m1c-12ch-sink-v2` `813f667`）

详见 `docs/引擎_16ch内部母线_v1.md`。仅离线内核 + JVM 单测 + 合成 PCM 回归，未接实车。

| 能力 | 文件 | 单测 |
|---|---|---|
| 16ch 内部母线 `B0–B11 + O0–O3`：多声道 PCM 解码/重采样 48k → InputRouter → 16 路 `ChannelStripDsp`（gain/polarity/整数+分数延时/PEQ/旁路）→ 16→12 矩阵（默认单位阵，O 列为 0）→ 等响 → 主增益/软限幅(-1 dBFS) → 现有 12ch `ThreeDaPacketizer` | `bus16/Bus16Pipeline.kt`、`AudioBlock16.kt`、`InputRouter.kt`、`MultiChannelPcmInput.kt`、`ChannelStripDsp.kt`、`DownmixMatrix16to12.kt`、`Packetizer12.kt` | `Bus16PacketRegressionTest`、`Bus16IsolationTest`、`Bus16MatrixTest`、`ChannelStripDspTest`、`Bus16BypassConsistencyTest`、`Bus16ConfigJsonTest` |
| 统一 JSON 配置 + 预设：矩阵/增益/延时/PEQ/氛围/等响/限幅/上混/钩子；`natural/live/surround/night/private` | `bus16/Bus16Config.kt` | `Bus16ConfigJsonTest`、`AmbienceQualityTest` |
| 7.1 氛围 O0–O3：稀疏 10–40 ms 早期反射 + 一阶全通去相关；默认关逐字节直通；湿声默认 -18 dB；200 ms 平滑 | `bus16/AmbienceProcessor.kt` | `AmbienceQualityTest` |
| 7.3 等响补偿（音量相关、1500 ms 慢插值、volume=1 直通）、软限幅 +6 dB 过载不超 ceiling、预设 LUFS 差 0.52 LU | `bus16/EqualLoudnessCompensator.kt`、`SoftLimiter.kt` | `AmbienceQualityTest` |
| 7.2 可选立体声上混（默认关，120 Hz 以下保持单声道，顶棚只给 2 kHz 以上空气感） | `bus16/StereoUpmixer.kt` | `AmbienceQualityTest.stereoUpmixKeepsBassMonoAndCeilingOnlyAir` |
| 7.5 自适应钩子默认全关 | `bus16/AdaptiveHooks.kt` | `EngineLifecycleTest` |
| 生命周期：`EngineController` 状态机、`FactoryPinController`（实时读快照 + dirty journal 持久化 + 读回校验 + shutdown hook）、`FocusController`（失焦立即暂停且恢复不自动续播）、`PlaybackWatchdog`（仅 playing&&routeReady 计时、切路由清锁） | `bus16/EngineController.kt`、`FactoryPinController.kt`、`FocusController.kt`、`Watchdog.kt` | `EngineLifecycleTest` |
| 复用 M1c 12ch 输出：`M1cThreeDaOutputPort` 薄适配 `AudioOutputFactory.openThreeDa`，只收 44,472 B 12ch 包，拒绝 52,704 B 16ch 包 | `android/M1cThreeDaOutputPort.kt` | `M1cThreeDaOutputPortTest` |
| 486/487 通话态：3DA 被 AudioPolicy 拒绝时瞬态回退 2ch、不锁 `failedThisBoot`；挂断 `onRouteReallowed` 重载当前曲 | `android/RoutingAudioSink.kt`、`EngineImpl.kt`、`api/AudioEngine.kt`、`bus16/EngineController.kt` | `CallStateTransientFallbackTest`、`EngineLifecycleTest` |

性能（JVM 离线）：48 kHz / block 256 / 16 路 DSP 全开 + 等响 + 限幅 **xRT ≈ 42.5×（多次 42–51×）、单核 CPU ≈ 2.35%**；
稳态音频线程净分配 ≈ 0；10 分钟连续渲染 + 切预设/开关氛围 5 s 跑完、无爆音/无越限。
**未验证**：实车 150 包 / 12ch 回采 / 30 min / 车机重启读回 / 通话态真车行为均未做；包格式只对齐仓库现有 12ch 参考路径，不声称与实车逐字节对齐。
