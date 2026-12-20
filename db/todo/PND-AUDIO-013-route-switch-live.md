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
related: [CON-AUDIO-002]
owner: UI·播放核心线
---

# 播放中 2ch→3DA 即时生效方案

- 现状：`routeSet` 只改偏好，RoutingAudioSink 只在 `configure()` 选 sink，播放中切路由不会即时生效（`CON-AUDIO-002`）。
- 待拍板：H5 切换后 reload 当前曲，还是 PlaybackService 监听 mode 变化重建 sink。
- 责任方：UI / 播放核心线。
