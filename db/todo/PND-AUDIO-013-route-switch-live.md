---
id: PND-AUDIO-013
title: 播放中 2ch→3DA 即时生效方案待拍板
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, routing, ui]
source: docs/真车大测试_20261220.md
evidence: []
related: [CON-AUDIO-002, PND-AUDIO-028]
owner: UI·播放核心线
---

# 播放中 2ch→3DA 即时生效方案

- 现状：`routeSet` 只改偏好，RoutingAudioSink 只在 `configure()` 选 sink，播放中切路由不会即时生效（`CON-AUDIO-002`）。
- **2026-12-20 裁决**：必须 reconfigure + reload 当前曲目；`setMode` 清 `failedThisBoot` 锁；485 未复验。通话态新引擎无真车数据，按待实测处理。
- 待拍板：H5 切换后 reload 当前曲，还是 PlaybackService 监听 mode 变化重建 sink（两者都必须落到 reconfigure/reload）。
- 2026-12-20 补充（云屿线）：M1b 新引擎 sink 需把「看门狗只 playing 计时 + 显式切路由清 `failedThisBoot` + 切换即 reconfigure」一并带进去。
- 责任方：UI / 播放核心线。
