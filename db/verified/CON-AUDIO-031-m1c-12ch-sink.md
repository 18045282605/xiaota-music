---
id: CON-AUDIO-031
title: M1c 3DA 12ch 输出链路落地（EngineImpl/RoutingAudioSink/Avtr3daAudioSink，仅 JVM 验证未实机）
type: conclusion
status: verified
confidence: medium
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, engine, m1c, 3da, 12ch, routing, watchdog, unit-test]
source: 分支 feat/m1c-12ch-sink-v3（基于 ea93073 / origin/main edce16e）；src/engine；docs/引擎契约_v1.md §3/§5/§7/§8；docs/云屿496_移交说明_v1.md
evidence: ["src/engine/src/main/java/com/xiaota/engine/android/ThreeDaOutput.kt", "src/engine/src/main/java/com/xiaota/engine/android/Avtr3daAudioSink.kt", "src/engine/src/main/java/com/xiaota/engine/android/RoutingAudioSink.kt", "src/engine/src/main/java/com/xiaota/engine/android/EngineImpl.kt", "src/engine/src/main/java/com/xiaota/engine/core/ThreeDaRenderPipeline.kt", "src/engine/src/test/java/com/xiaota/engine/android/EngineImpl3daTest.kt", "src/engine/src/test/java/com/xiaota/engine/android/RoutingAudioSinkTest.kt", "src/engine/src/test/java/com/xiaota/engine/android/Avtr3daAudioSinkTest.kt"]
related: [CON-AUDIO-002, CON-AUDIO-006, CON-AUDIO-026, CON-AUDIO-027, CON-AUDIO-028]
owner: 引擎线
---

# 结论（2026-12-20，JVM 单测；未实机）

M1c 把 `open(THREE_DA_12CH)` 从恒失败做成真实 12ch 输出路径，同时保留打开失败回退 2ch 与守卫语义：

- **3DA 输出**：按 `AudioDeviceInfo.address` 含 `bus10_3da_out` 选设备，不写死 dev id；ENC=1001 / 48000 / Java 入参 mask `0x000B58FC` / 12ch，buffer 6 包（266,832 B）；`AudioTrack.volume` 恒 1.0f，音量走末级数字衰减。建轨日志记录 request/actual mask 与路由设备（HAL 实际 `0x0002d63f` 为 12 bit，不改协议）。
- **12ch 渲染/打包**：`ThreeDaRenderPipeline` 将输入 PCM 转 48 kHz，FL/FR 走 `ChannelProcessor` + 预设/音量平滑 + 响度计量，输出 12ch double（其余 10 通道暂置 0）；`ThreeDaPacketizer` 组 44,472 B 包，`metaFrames`（N，默认 826）/`payloadFrames`（默认 1024）/`channels`/`dither`/`seed` 可配置且默认逐位不变。
- **`Avtr3daAudioSink`**：Media3 12ch sink，非阻塞写 + pending 反压续写不重跑 DSP；看门狗只在 `playing` 计时，>6 s 抛 `WriteException(-101)`，`play()/pause()` 清零；未 playing 阻塞不误判（复刻 CON-AUDIO-006）。
- **`RoutingAudioSink` + `EngineRenderersFactory`**：AUTO 优先 3DA；设备缺失/建轨失败回退 2ch 并锁本次进程；`routeSet` 只写偏好，sink 仅在 `configure` 选路，需 reconfigure/reload；显式 `setRoutingMode(THREE_DA/STEREO_2CH)` 清 `failedThisBoot`；运行期 3DA 写失败/看门狗超时自动切 2ch，依次回调 `onRouteChanged`、`onFallbackResync(positionUs)`。
- **`EngineImpl`**：`open(THREE_DA_12CH)` 成功路径、`submitPcm` 12ch 组包输出、打开失败仍 false 并锁 2ch、`applyPreset` 守卫逻辑不变、运行期写失败重建 2ch 并回调；3DA `selfTest` 写 150 包静音并统计 underrun/短写。

## 验证

- `cd src && gradle :engine:testDebugUnitTest --no-daemon`：**102 项全过**（原 76 + 新增 26）。
- 新增：`ThreeDaCoreTest`（5，打包参数可配置/12ch 流水线/重采样）、`ThreeDaDeviceSelectorTest`（3，按 address 选设备）、`Avtr3daAudioSinkTest`（7，组包/反压/看门狗/写失败/数字音量/尾包）、`RoutingAudioSinkTest`（6，选路/失败回退锁/运行期回调/看门狗/configure 才切路由）、`EngineImpl3daTest`（5，打开/组包/守卫/回退/运行期写失败）；更新 `EngineImplTest` 1 项断言。

## 对照云屿 496 移交说明（2026-12-20）

- **Avtr3daAudioSink / ThreeDaPacketizer 口径**：对齐云屿 496 基线；协议验证到 MCR metadata 层（magic `0xFFFFAF3D`、N=826 metadata 19,824 B、payload 1024 帧、44,472 B 包、12ch FL/FR/…顺序），N/payload/channels/dither/seed 可配置且默认逐位保持金标准。
- **写失败 / 6 s 看门狗锁 2ch**：`Avtr3daAudioSink` 仅 `playing` 计时，>6 s 抛 `-101`；`RoutingAudioSink` 捕获写失败/看门狗后自动切 2ch、置 `failedThisBoot` 锁本次进程，并依次回调 `onRouteChanged` / `onFallbackResync(positionUs)`；启动失败回退 2ch 不触发 resync；平板无 3DA/无 SDK 自动降级不崩。
- **dev id 29 不能写死**：`ThreeDaDeviceSelector` 只按 `AudioDeviceInfo.address` 含 `bus10_3da_out` 选设备；代码/测试中无 dev id 29 常量。
- **真车出声 probe18 未验收**：本条目仅 JVM 单测（102 项全过），不构成真车出声结论；probe18 尚未验收，需做各通道单音/扫频外采确认 12ch→25 喇叭映射、metadata 最小集、buffer 节奏、N 是否固定 826 与尾部 195 帧处理。

## 未覆盖 / 未实车（不得据此下可靠性结论）

- **真车出声 probe18 未验收**：各通道单音/扫频外采确认 12ch→25 喇叭映射、metadata 最小集、buffer 节奏、N 是否固定 826、尾部 195 帧处理均未验收。
- 150 包/12ch 回采实车未做过，仅有 66 包/122,298 帧/2.55 s、underruns=0、-101 的旁证；没有合法包样本/sha；12ch 采集通路未验证。
- 12 路 DSP 完整链/上混/分频/主 limiter/随速补偿未接入（当前仅 FL/FR 有声）。
- 通话态（`MODE_IN_CALL`）无真车数据，需先做最小复现和日志采集。
- 原厂 pin/restore 不在本线；原厂不会自动恢复，需要 dirty journal 启动恢复（原厂集成线）。
