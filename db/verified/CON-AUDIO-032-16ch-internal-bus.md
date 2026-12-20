---
id: CON-AUDIO-032
title: 16ch 内部母线离线内核落地（B0–B11 + O0–O3，氛围/等响/限幅/生命周期，仅 JVM 离线验证未实车）
type: conclusion
status: verified
confidence: medium
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, engine, 16ch, internal-bus, ambience, equal-loudness, limiter, unit-test]
source: 分支 feat/16ch-internal-bus-v2（基线 feat/m1c-12ch-sink-v2 813f667）；docs/引擎_16ch内部母线_v1.md；src/engine
evidence: ["src/engine/src/main/java/com/xiaota/engine/bus16/Bus16Pipeline.kt", "src/engine/src/main/java/com/xiaota/engine/bus16/ChannelStripDsp.kt", "src/engine/src/main/java/com/xiaota/engine/bus16/AmbienceProcessor.kt", "src/engine/src/main/java/com/xiaota/engine/bus16/EqualLoudnessCompensator.kt", "src/engine/src/main/java/com/xiaota/engine/bus16/SoftLimiter.kt", "src/engine/src/main/java/com/xiaota/engine/bus16/FactoryPinController.kt", "src/engine/src/main/java/com/xiaota/engine/bus16/EngineController.kt", "src/engine/src/main/java/com/xiaota/engine/android/M1cThreeDaOutputPort.kt", "src/engine/src/test/java/com/xiaota/engine/bus16/Bus16PacketRegressionTest.kt", "src/engine/src/test/java/com/xiaota/engine/bus16/AmbienceQualityTest.kt", "src/engine/src/test/java/com/xiaota/engine/bus16/EngineLifecycleTest.kt"]
related: [CON-AUDIO-021, CON-AUDIO-031, VEH-AUDIO-003, PND-AUDIO-052, PND-AUDIO-053]
owner: 引擎线
---

# 结论（2026-12-20，JVM 离线单测；未实车）

16ch 只存在于引擎内部；3DA 主输出仍 12ch、44,472 B/包，协议与 M1c 12ch 路径复用未改：

- **数据流**：PCM 2/6/8/12ch（PCM16/float/24/32bit，任意采样率）→ 输入层重采样 48 kHz → InputRouter → 16ch float32 `B0–B11` 主母线 + `O0–O3` 扩展/AUX 母线 → 16 路独立 `ChannelStripDsp`（gain → polarity → 整数/分数延时 → PEQ，全部可旁路）→ 可选氛围 AUX 湿声 → 16→12 矩阵（默认 `G[j][j]=1`，O 列为 0）→ 等响补偿 → 主增益/软限幅 → 现有 `ThreeDaPacketizer`（默认 dither 关，clamp/round/int16 小端）。
- **逐字节回归**：默认直通配置与仓库现有 12ch 参考路径逐字节一致（44,472 B/包、header/magic/payload 计数/`totalChans=12`）；dither 同 seed 一致；PCM16/float/2/6/8ch 0 LSB。
- **16ch 隔离与矩阵**：O0–O3 注入默认矩阵输出全零；G 非零叠加正确；O 列只有显式给系数才进入输出；矩阵 block 边界原子热更新。
- **DSP**：每路增益/极性/整数延时逐样本/0.5、1.5 样本分数延时/PEQ 频响/旁路通过；16 路无相邻串扰。
- **7.1 氛围**：O0 前场 / O1 后场 / O2 顶棚 / O3 低频填充；稀疏 10–40 ms 早期反射 + 一阶全通去相关；默认关逐字节直通；默认 return -18 dB（湿声约 -17 dB）；开关 200 ms 平滑；无削波/无爆音/无单声道严重抵消。
- **7.3 等响/动态**：音量相关宽缓 shelf（默认 120 Hz +2.5 dB max、8 kHz +1.5 dB max，1500 ms 慢插值，volume=1.0 时 0 dB 逐位直通）；软限幅默认 -1 dBFS，+6 dB 过载输出不超 ceiling；5 预设 LUFS(I) 极差 0.52 LU。
- **7.2 上混**：默认关；开启时 120 Hz 以下保持单声道、顶棚只给 2 kHz 以上空气感；7.5 自适应仅接口默认全关。
- **生命周期**：`FactoryPinController` 启动实时读原厂快照落盘 dirty journal → 写 EQ 全 0 + surround(2) → 等 200 ms → 读回校验；失败恢复基线；正常 stop 恢复；强杀后新实例先恢复旧 journal 再读新基线（内存 + 文件 journal 测试）；`FocusController` 失焦立即暂停、恢复不自动续播；`PlaybackWatchdog` 仅 `playing && routeReady` 计时、暂停/缓冲/失焦不计时、显式切路由清锁；`switchRoute` 重建 sink 并回调 `onReconfigureCurrentTrack`；测试静默模式禁止自动起播/后台抢焦点。
- **M1c 复用与通话态**：`M1cThreeDaOutputPort` 仅薄适配 `AudioOutputFactory.openThreeDa`，只收 44,472 B 12ch 包、拒绝 52,704 B 16ch 包；`RoutingAudioSink`/`EngineImpl`/`EngineController` 对通话态 3DA 被拒（status -38）瞬态回退 2ch、不锁 `failedThisBoot`，挂断 `onRouteReallowed` 重载当前曲。
- **性能**：48 kHz / block 256 / 16 路 DSP 全开 + 等响 + 限幅：xRT ≈ 42.5×（多次运行 42–51×）、单核 CPU ≈ 2.35%；稳态音频线程净分配 0（audioPathDelta=0 B）；10 分钟（28,800,000 帧 / 28,125 包）切预设/开关氛围连续渲染无爆音/无越限；30 s 延时无漂移。

## 验证

- `cd src && gradle :engine:testDebugUnitTest --no-daemon`：**161 项全过**（M1c 基线 102 + 本增量 59）。
- 新增测试：`Bus16PacketRegressionTest`、`Bus16IsolationTest`、`Bus16MatrixTest`、`ChannelStripDspTest`、`Bus16BypassConsistencyTest`、`Bus16ConfigJsonTest`、`AmbienceQualityTest`、`Bus16PerformanceTest`、`EngineLifecycleTest`、`M1cThreeDaOutputPortTest`、`CallStateTransientFallbackTest`。

## 未覆盖 / 未实车（不得据此下可靠性结论）

- **未实车**：仅离线内核 + JVM 单测 + 合成 PCM 回归；150 包自检 / 真正 12ch 回采 / 30 min 未做；无 44,472 B 合法包样本/sha；包格式只对齐仓库现有 12ch 参考路径，**不声称与实车逐字节对齐**。
- 车机重启后的原厂读回未验证；下次上车先读当前快照再决定恢复/pin。
- 通话态无真车数据，485 尚未复验，不能把 484 的 -101 当作已修复；不承诺自动恢复可靠。
- 12 路→25 喇叭 physical/delay_ms/极性未闭环，本增量未填写任何猜测值。
- 跨音源 LUFS 慢速归一（7.4）未接入；7.5 自适应默认关闭。
