---
id: CON-DSP-001
title: SpatialRenderer 默认 DIRECT 下 B 直通、O 静音，41 项单测通过
type: conclusion
status: verified
confidence: medium
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, dsp, spatial, unit-test]
source: aurora06/HANDOFF.md
evidence: ["外部: /home/user/Doubao/chats/38461143341889794/aurora06/audio-core/src/main/kotlin/com/aurora06/audio/SpatialRenderer.kt", "外部: /home/user/Doubao/chats/38461143341889794/aurora06/audio-core/src/test/kotlin/com/aurora06/audio/SpatialRendererTest.kt"]
related: [VEH-AUDIO-003, MEA-20261220-05, PND-AUDIO-027]
owner: AURORA-06 引擎线
---

# 结论

`SpatialRenderer` 支持 16 路输入（B0–B11 + O0–O3）→ 12 路输出，`SpatialPreset` 含 DIRECT/CONCERT/CINEMA/AMBIENT，默认 DIRECT；DIRECT 下 B 直通、O 静音。

## 证据

- `:audio-core:test` 41/41 通过（含 `SpatialRendererTest` 6 项、`AuroraAudioEngineTest` 14 项）
- 已修复 frontWide 判断误用总线索引导致全部 O 被 −18 dB 衰减的 bug，改为 `o == 0 || o == 1`

## 边界

- 仅 JVM 单测；未装车、未做 16ch/SpatialPreset A/B 与 30 分钟稳定性验收（`PND-AUDIO-027`）
