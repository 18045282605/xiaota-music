---
id: PND-AUDIO-033
title: Media3 接入新引擎（≤8ch 输入与实车播放链路）
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, media3, exoplayer, engine, integration, todo]
source: docs/引擎_真车验收清单_v1.md；交接回复_云屿调音_给AURORA06_20261220.md
evidence: []
related: [CON-AUDIO-010, PND-AUDIO-010, PND-AUDIO-014, PND-AUDIO-028]
owner: 引擎线 / 云屿线
---

# Media3 接入新引擎

- 目标：把 Media3 / ExoPlayer 的解码输出接入新引擎（引擎输入 ≤8ch PCM），经 `RoutingAudioSink` 输出 3DA 12ch / 2ch，并实车验证切歌、seek、暂停、长播与音质档位切换。
- 前置条件 / 阻塞：`CON-AUDIO-010` 已确认 12ch 源解码限制（12ch Vorbis→1ch 静音、12ch WAV 报错），引擎只接 ≤8ch；M1b HYBRID 策略（`PND-AUDIO-014`）与路由切换即时生效（`PND-AUDIO-013`）需先落地。
- 当前状态：**todo**——尚未接线实车验证。
- 验收标准：实车播放无静音/爆音，`dumpsys media.audio_flinger` 看到 3DA 12ch DIRECT 输出；切歌/seek/暂停/长播 ≥10 min 日志无错误；回归记录入 `db/measured/`。
