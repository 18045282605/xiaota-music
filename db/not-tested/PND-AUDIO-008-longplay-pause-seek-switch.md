---
id: PND-AUDIO-008
title: 长播 ≥10 min、暂停 15 s、切歌/seek 各 ≥10 次、3DA↔2ch 手动切换未验
type: pending
status: not_tested
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, 3da, watchdog, pending]
source: docs/引擎_真车验收清单_v1.md
evidence: []
related: [CON-AUDIO-006, CON-AUDIO-007, PND-AUDIO-011, PND-AUDIO-016]
owner: 引擎线
---

# 长稳与切换复验（485 后余项）

- 当前状态：**not_tested 未实测**——485 只验了冷启 >8 s 不 −101 与换曲/切音质全程 3DA
- 待验：暂停 15 s 再播不得 −101；切歌 / seek 各 ≥10 次；长播 ≥10 min 无 underrun；`dumpsys media.audio_flinger` 对照 12ch DIRECT 线程 underruns/writes；Phase B 点 AUTO / 3DA / 2ch 即时生效且不爆音；通话态瞬态回退全链路。
- **2026-12-20 补充**：新引擎通话态**无真车数据**，按待实测；云屿 486/487 仅作参考。路由切换必须先 reconfigure/reload，`setMode` 清 `failedThisBoot`，485 未复验。
- 前置条件：488 装车 + 独占时间窗（PND-AUDIO-017）
- 验收标准：logcat 无 −101/误判；audio_flinger 12ch DIRECT 线程持续挂载
