---
id: CON-AUDIO-027
title: M1b 2ch 渲染落地（AudioTrack PCM16 直出 + DSP/守卫/响度 + Media3 sink/factory，仅 JVM 验证未实机）
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, engine, m1b, 2ch, audiotrack, media3, unit-test]
source: 分支 feat/m1b-2ch-render（commit 见最终汇报）；src/engine；docs/引擎契约_v1.md §3/§4/§6/§7
evidence: ["src/engine/src/main/java/com/xiaota/engine/android/EngineImpl.kt", "src/engine/src/main/java/com/xiaota/engine/android/AudioOutput.kt", "src/engine/src/main/java/com/xiaota/engine/android/EngineAudioSink.kt", "src/engine/src/main/java/com/xiaota/engine/android/EngineRenderersFactory.kt", "src/engine/src/main/java/com/xiaota/engine/core/StereoRenderPipeline.kt", "src/engine/src/main/java/com/xiaota/engine/core/PcmInputProcessor.kt", "src/engine/src/main/java/com/xiaota/engine/core/PresetGuard.kt", "src/engine/src/test/java/com/xiaota/engine/android/EngineImpl2chTest.kt", "src/engine/src/test/java/com/xiaota/engine/android/EngineAudioSinkTest.kt", "src/engine/src/test/java/com/xiaota/engine/core/StereoRenderPipelineTest.kt", "src/engine/src/test/java/com/xiaota/engine/core/PresetGuardTest.kt"]
related: [CON-AUDIO-013, CON-AUDIO-026, PND-AUDIO-033, PND-AUDIO-036]
owner: 引擎线
---

# 结论（2026-12-20，JVM 单测 + APK 构建；未实机）

M1b 2ch 渲染在 `feat/m1b-2ch-render` 落地：`EngineImpl` 从骨架换成真实 2ch 输出，契约 v1.1 接口不变（`AudioEngine` 签名未改）。

## 实现口径

- **AudioTrack 直出**：`STEREO_2CH` 固定 48 kHz / PCM16 / STEREO（`EngineSpec.SAMPLE_RATE` + 契约 §7 int16），建轨后 `AudioTrack.setVolume(1.0f)`，此后不再缩放；用户音量由 `setMasterVolume` / `EngineAudioSink.setVolume` 在引擎末级做 130 ms raised-cosine 数字衰减。
- **DSP/计量/守卫**：`StereoRenderPipeline` 接左右 `ChannelProcessor`（增益/PEQ/延时/极性/静音）与 `LoudnessMeter`（BS.1770-4）；`PresetGuard` 对 12 通道 PEQ 逐通道跑 `CurveGuard.report` 合并报告，超限按曲线域逐次减半回缩后返回最终 `GuardReport`；预设热切换块边界 `AtomicReference` 交换 + 10 ms 淡出/淡入，音频线程零分配（稳态 1000 块 <16 KB，单测覆盖）、无锁。
- **输入能力**：PCM16 / float / 24bit / 32bit，1–8 通道，任意采样率（三次 Hermite 流式重采样到 48 kHz；同采样率旁路）；1ch 复制、2ch 直通、5.1/7.1 等基础下混。
- **Media3 接入与本地文件**：`EngineAudioSink` 实现 `AudioSink`（非阻塞写；未写完留 pending，Media3 重投同一输入包只续写 pending 不重跑 DSP；`getCurrentPositionUs` 用已写帧 + 单调时钟）；`EngineRenderersFactory(context, fallbackResync)` 继承 `DefaultRenderersFactory`，`ExoPlayer.Builder(context, EngineRenderersFactory(context))` 即可把本地文件解码后的 PCM 送进 2ch 链路。
- **回调 v1.1**：open / close / 手动切路由 / 运行期回退触发 `onRouteChanged(status)`；自动回退随后 `onFallbackResync(positionUs)`；回调异常隔离。
- **未做（边界）**：12ch/3DA16 真车直出与 `Avtr3daAudioSink`/`RoutingAudioSink`、原厂 SDK pin/restore、主 limiter/分频/上混、UI 改动。

## 验证

- `cd src && gradle :engine:testDebugUnitTest --no-daemon`：**71 项全过**（原 42 + 新增 29；含本地 WAV 磁盘读取→sink→48k PCM16 输出、反压续写逐字节对比、44.1k 重采样帧数/幅值、130 ms 音量斜坡、CurveGuard 回缩、零分配采样）。
- `gradle :app:assembleDebug --no-daemon`：debug APK 构建成功。
- 环境限制：沙箱无真机/模拟器/声卡，**未验证真实 AudioTrack 出声、ExoPlayer 本地解码、切歌/seek/通话态/长稳**；JVM 单测使用 `FakeAudioOutput`/`VirtualAudioOutput`（Android stub 下 SDK_INT=0 时 `EngineImpl` 默认走虚拟后端）与本地 WAV PCM 数据。
