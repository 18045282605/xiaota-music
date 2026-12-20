---
id: PND-AUDIO-027
title: 16ch/SpatialRenderer 实车 A/B 与 Media3 接入未做
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, 16ch, spatial, playback]
source: aurora06/HANDOFF.md
evidence: []
related: [CON-DSP-001, MEA-20261220-05, PND-AUDIO-028]
owner: AURORA-06 引擎线
---

# 16ch/SpatialRenderer 实车 A/B 与 Media3 接入

- 目标：App UI 暴露后，装车做 DIRECT/CONCERT/CINEMA/AMBIENT A/B；无爆音、切模式无音量跳变；峰值 ≤ −0.3 dBFS；连续 30 分钟无 underrun/短写/包错位；之后把 Media3 PCM 接进 `AuroraAudioEngine`，补 44.1k/96k→48k 重采样。
- 当前状态：代码/41 项单测/APK 已就绪（`MEA-20261220-05`），未装车验收。
- 前置：`PND-AUDIO-028` UI 暴露；车机在线。
