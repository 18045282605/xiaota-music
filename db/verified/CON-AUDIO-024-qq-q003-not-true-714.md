---
id: CON-AUDIO-024
title: QQ Q003「7.1.4」非真 7.1.4：12ch 仅 9 个独立通道
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: 0701205041A00540
tags: [audio, qq, spatial, source, conclusion]
source: 对话 2026-12-20 小塔音乐引擎；MEA-20261220-08
evidence: ["MEA-20261220-08", "Doubao/chats/2026-12-20/new-chat-6/q003test/q003_12ch_30s.wav"]
related: [MEA-20261220-08, CON-AUDIO-025, CON-AUDIO-010, CON-AUDIO-012]
owner: 引擎线 / 云屿播放线
---

# 结论

**QQ 音乐 `Q003`「臻品全景声 7.1.4」是 12 声道 Ogg Vorbis 容器，但实测样本不是 12 路独立 7.1.4，而是 5.1 核心 + 三对重复/派生通道。**

## 证据

- 30 秒 12ch WAV 中 `c6=c7`、`c8=c9`、`c10=c11` 三对逐样本完全相同（max abs diff = 0）；去重后仅 9 个唯一通道，SVD 秩 = 9。
- c0–c5 为 5.1 核心：c3 为 LFE；c4/c0 相关 −0.8348，c5/c1 相关 −0.8541（强反相）；c2 与 c0/c1 相关 0.87/0.84。
- c8–c11 只有 −64.47 / −71.17 dBFS 近静音；c6–c11 六路合计能量仅占 −11.72 dB（约 6.7%），前六路占约 93.3%。
- 477 实测把 c0–c7 转成 8ch FLAC 只是 7.1 布局打包，c6/c7 仍是派生通道，没有独立高位四通道。

## 适用范围 / 边界

- 结论基于《我不难过》30 秒实测样本；跨曲稳定性待抽查，但逐样本重复与秩 9 是文件级硬证据。
- 仍可称“12 声道封装 / 多声道流”，但不能称“真 7.1.4 离散通道”；不应为了它引入 GPLv3 ffmpeg-kit 或投入 12ch 软解。
- 真多声道当前首选是 `Q001` 5.1 FLAC（`CON-AUDIO-025`）。

## 未决 / 备注

- `Q005` 4.0、杜比、DTS:X 的真流未取到，见 `PND-AUDIO-040`；网易云/酷狗会员档见 `PND-AUDIO-038/039`。