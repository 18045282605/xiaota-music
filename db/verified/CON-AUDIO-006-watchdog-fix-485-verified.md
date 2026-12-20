---
id: CON-AUDIO-006
title: 3DA 看门狗修复（dd9ab10）485 实车复验通过：冷启 >8 s 不回落
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, 3da, watchdog, fix, conclusion]
source: docs/引擎_真车验收清单_v1.md §4.1
evidence: ["docs/引擎_真车验收清单_v1.md", "docs/真车大测试_20261220.md"]
related: [CON-AUDIO-002, CON-AUDIO-007, MEA-20261220-03, PND-AUDIO-008, PND-AUDIO-014]
owner: 引擎线
---

# 结论

**云屿 485 实车（10:09）验证：看门狗修复有效**——冷启 `configure → route=3DA` 后等 >8 s 不再出现 −101/2ch 回落；换曲、切音质全程 `route=3DA`。

## 修复规则（cloudisle dd9ab10）

- `Avtr3daAudioSink.drainPending()`：`DRAIN_BLOCKED` 时若 `!playing` → 清计时直接返回；**看门狗只在 playing==true 时计时**；`play()` / `pause()` 清 `blockedSinceMs / blockedRetries`
- `AudioRouteController.setMode()`：切到非 `STEREO_2CH` 且 `failedThisBoot` 置位 → 清锁，允许下次 configure 重试 3DA

## 边界 / 未验

- 485 只验了冷启 >8 s 与换曲/切音质；暂停 15 s、切歌/seek 各 ≥10 次、3DA↔2ch 手动切换不爆音、长播≥10 min 仍未做（PND-AUDIO-008）
- 486 暴露另一类失败：蓝牙通话态被系统拒绝 → 瞬态回退，见 CON-AUDIO-007
- 三条规则要搬进 xiaota-music 新引擎 sink → PND-AUDIO-014
