---
id: PND-AUDIO-028
title: App UI 暴露 16ch / SpatialPreset 与预设切换
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, ui, 16ch, spatial]
source: aurora06/HANDOFF.md
evidence: []
related: [PND-AUDIO-010, PND-AUDIO-013]
owner: AURORA-06 引擎线 / UI 播放核心线
---

# App UI 暴露 16ch / SpatialPreset

- 现状：`EngineLabRunner.kt` 仍只写 12ch/单通道测试音；`:app` 尚未暴露 16ch 输入与 `SpatialPreset` 切换。
- 目标：UI 可选 16ch 输入与 DIRECT/CONCERT/CINEMA/AMBIENT；切换即 reconfigure/重建 sink（避免只改偏好不生效，参见 `PND-AUDIO-013`）。
- 验收：切换后立即听到/回采到对应预设；无爆音。
