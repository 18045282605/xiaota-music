---
id: CON-AUDIO-011
title: DSP 性能余量巨大：Kotlin 实时链足够，C++ 内核不做
type: conclusion
status: verified
confidence: medium
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, dsp, performance, cpu, conclusion]
source: docs/真车大测试_20261220.md
evidence: ["docs/真车大测试_20261220.md", "docs/引擎_真车验收清单_v1.md", "docs/裁决_20261220.md"]
related: [MEA-20261220-01, CON-AUDIO-012]
owner: 引擎线
---

# 结论

**实测余量巨大，M1 用 Kotlin 实时链做基线，C++ 内核不投入**：

- `AvtrEQ dsp perf`：avgBlock 0.06–0.20 ms · maxBlock ≤0.59 ms · rt 129–430× · frames 1152/blk · clip=0 · miss=0 · 2ch enc=2 sr=44100/48000
- 回退后首条冷启 avgBlock 0.926 / maxBlock 2.305 ms、rt 28×
- CPU `/proc/<pid>/stat` 10 s 采样：播放 + UI 约 **8.1% 单核**（utime+stime 11.6 s→12.4 s / 10.3 s）
- 裁决：C++ 内核保留同 API 性能替换位置，但只有 M1c 车机 CPU 实测不达标才启动（当前数据支持不做）

## 边界

- 单次车机实测（云屿 484 2ch/3DA 回退链）；新引擎 Kotlin 链的实测待 M1c
