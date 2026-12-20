---
id: PND-AUDIO-018
title: P0 #2b 原厂 surround s1/s2/s3/s5/s7 多轮复测未做
type: pending
status: not_tested
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, dsp, surround, measurement]
source: 交接回复_云屿调音_给AURORA06_20261220.md
evidence: []
related: [CON-AUDIO-005, MEA-20261220-02]
owner: 测量线 / 云屿线
---

# P0 #2b 原厂 surround 多轮复测

- 目标：固定 3DA 12ch 输出，依次写 surround=1/2/5/7（每次写后读回，测完恢复原值），同手机同位置连续录音，每个状态 2–3 次重复，交替顺序排除漂移。
- 当前状态：未做；本线 full2 的 s1/s3/s5/s7 指纹作为当前基线，默认原厂状态暂冻结在快照 s2、不依赖。
- 分析：1/3 oct 差分与总 RMS，专项看 400–800 Hz（尤其 500 Hz 的 +2.5~+3 dB 是否可重复）。
- 结论用途：最终决定 3DA 下锁哪个原厂声场参考态。
