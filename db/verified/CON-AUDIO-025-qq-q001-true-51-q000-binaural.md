---
id: CON-AUDIO-025
title: QQ Q001 是真 5.1 FLAC；Q000 是 2ch 双耳成品
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: 0701205041A00540
tags: [audio, qq, spatial, source, conclusion]
source: 对话 2026-12-13 / 2026-12-19 小塔音乐引擎；MEA-20261220-08
evidence:
  - "Doubao/chats/2026-12-13/new-chat-9/Q000.flac (44.1k/2ch/16bit, sha256 eece87f01b2edbb16fa9d037893a0c02e9d479887f63dd8953759456602b7234)"
  - "MEA-20261220-08"
related: [MEA-20261220-08, CON-AUDIO-024, CON-AUDIO-008, CON-AUDIO-010]
owner: 引擎线 / 云屿播放线
---

# 结论

**QQ 音乐真正可用的多声道源是 `Q001` 真 5.1 FLAC；旧 `Q000` 是 2ch 双耳化成品，不是多声道/对象音源。**

## 证据

- **Q001**：文件头/解码为 5.1 side / 44.1 kHz / 16-bit FLAC（`q001.flac` 原生解码 6 路）；2026-12-19 云屿实测《晴天》80,437,198 B、《向野》75,031,406 B，`fLaC` 头有效，6ch FLAC 原生解码稳定、电平正常；无需转码等待。
- **Q000**：`Q000.flac` 头为 44.1 kHz / 2ch / 16-bit；截断样本前 30 秒 L/R 相关 0.8991（历史全曲 0.862），是已双耳化的成品立体声，不应再被原厂上混二次处理。
- **Q003**：12ch 但实为 5.1 + 三对派生/重复通道，见 `CON-AUDIO-024`；不是真 7.1.4。

## 适用范围 / 边界

- 当前车机/新引擎的第一优先多声道源是 Q001；平板端输出仍是 2ch，Q001 的 6ch 需 3DA/新引擎链路（`PND-AUDIO-033/036`）实车复验。
- `Q005` 4.0、杜比、DTS:X 当轮 404/104003，真伪未验（`PND-AUDIO-040`）；网易云、酷狗会员档未验（`PND-AUDIO-038/039`）。

## 未决 / 备注

- Q001 的响度、动态与 2ch SQ 的 A/B 听感/空间感对比，见 `PND-AUDIO-041`。