---
id: CON-AUDIO-013
title: 响度与增益硬口径（BS.1770-4 用 De Man 系数；AudioTrack volume 恒 1.0f）
type: conclusion
status: verified
confidence: medium
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, loudness, gain, convention, conclusion]
source: docs/裁决_20261220.md §二
evidence: ["docs/裁决_20261220.md", "docs/引擎契约_v1.md"]
related: [CON-AUDIO-012, PND-AUDIO-009]
owner: 引擎线
---

# 结论（两条硬口径）

1. **BS.1770-4 K 加权不要用 RBJ 近似**：云屿 484 的 RBJ 近似在 1 kHz 读数偏低约 0.26 dB；引擎改用 De Man 官方系数（48 kHz 与标准表逐位一致），单测 1 kHz −20 dBFS 立体声读数 −20.0 ±0.1 LUFS
2. **AudioTrack volume 必须 1.0f**，用户音量走引擎末级数字衰减；写失败 / 6 s 看门狗 → 本次开机锁 2ch 并回调播放器 seek 到失败位置（云屿 RoutingAudioSink 已验证）

## 备注

- 这两条写入 `docs/引擎契约_v1.md`；车上参考表对照未做（PND-AUDIO-009）
