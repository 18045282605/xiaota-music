---
id: CON-AUDIO-002
title: 云屿 484 冷启动必掉 2ch 的根因是 3DA 看门狗误杀 + failedThisBoot 锁死
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, 3da, watchdog, bug, conclusion]
source: docs/真车大测试_20261220.md
evidence: ["docs/真车大测试_20261220.md", "外部: stream_retest1.txt"]
related: [MEA-20261220-01, CON-AUDIO-001, PND-AUDIO-011]
owner: 引擎线
---

# 结论

1. **看门狗误判（P0）**：`Avtr3daAudioSink.drainPending()` 在 `DRAIN_BLOCKED` 时不论是否在播放都计时，超过 `STALL_TIMEOUT_MS=6000` 抛 `ThreeDaWriteException(-101)`。冷启动等待 NE 流地址期间 ExoPlayer 灌静音占位把 231.6 ms 缓冲填满，必触发 −101 回退 2ch（`posUs=0` 指纹）。
2. **failedThisBoot 锁死（P1）**：`preferThreeDa()` 依赖 `!failedThisBoot`；`setMode()` / H5 `routeSet(mode)` 不清锁 → UI 选 3DA 无效，只能杀进程重启。

## 修复（cloudisle 本地 `dd9ab10`，未 push / 未编译）

- `drainPending()`：`DRAIN_BLOCKED` 时若 `!playing` → 清计时、直接返回 `DRAIN_BLOCKED`；`play()` / `pause()` 清 `blockedSinceMs / blockedRetries`；超时文案追加 `playing=$playing`
- `AudioRouteController.setMode()`：切非 `STEREO_2CH` 且 `failedThisBoot` 置位 → 清锁并打日志 `explicit route -> X: clear failedThisBoot, allow 3DA retry`

## 未决

- `routeSet` 只改偏好，播放中从 2ch 切回 3DA 不会即时生效（RoutingAudioSink 只在 `configure()` 选 sink）→ 待 UI / 播放核心线定，见 `PND-AUDIO-013`
- 485 上车复验见 `PND-AUDIO-011`
