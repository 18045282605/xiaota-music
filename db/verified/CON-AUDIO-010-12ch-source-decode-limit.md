---
id: CON-AUDIO-010
title: 12ch 源解码限制：12ch Vorbis→1ch 静音、12ch WAV ExoPlayer 报错 → 引擎输入 ≤8ch
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, decode, exoplayer, media3, conclusion]
source: docs/裁决_20261220.md（修订 4）
evidence: ["docs/裁决_20261220.md", "docs/引擎契约_v1.md"]
related: [CON-AUDIO-012, MEA-20261220-01]
owner: 引擎线
---

# 结论

**引擎只接收 ≤8ch PCM（与云屿 Avtr3daAudioSink 一致），不能直接吃 12ch 源**：

- 12ch Vorbis 系统解码 → 1ch 静音（已实测坑）
- 12ch WAV 用 ExoPlayer 播 → 报 `Invalid audio buffer size`（已实测坑）
- 5.1 / 7.1 原生解码后由引擎上混到 12ch（上混默认 off）
- 7.1.4 源需播放核心侧先转码，或由引擎上混（默认 off，需实测）；Q003 7.1.4 软解（12ch Vorbis→8ch FLAC）依赖 ffmpeg-kit（GPLv3，APK 84 MB）→ **新主体默认不带，留在云屿 484 回退版**
- Q001 6ch FLAC 原生直出已在云屿 484 验证：原生解码 + 原生进 DSP 6→2、无转码等待、稳定（新引擎 sink 待 M1b 复验；12-20 QQ 风控阻塞）
- 12-20 16:xx 复核：Q003 12ch 实为 5.1 核心 + 三对重复/派生通道（去重后 9 个独立通道，见 `CON-AUDIO-024`），不是真 7.1.4；为 Q003 引入 12ch 软解/GPL ffmpeg-kit 的收益进一步降低，真多声道优先 Q001 5.1。