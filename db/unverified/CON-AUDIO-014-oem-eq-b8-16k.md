---
id: CON-AUDIO-014
title: 原厂 9 段 b8（16 kHz）是否有效未知（full2 无响应）
type: conclusion
status: unverified
confidence: low
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, oem-dsp, eq, unverified]
source: aurora06/docs/factory_dsp_overlay.md
evidence: ["外部: aurora06/docs/factory_dsp_overlay.md (G2 b8)", "外部: measurements/from_cloudisle/ch12_baseline_U7Pro_center_ear_subset.csv (10 kHz 普遍 −11~−40 dB)"]
related: [CON-AUDIO-004, MEA-20261220-02]
owner: AURORA-06 线
---

# 未验证结论

- full2 G2：b8 标称 16 kHz 段写 ±3 dB，在 16 kHz 分析带**无显著变化**
- 可能原因：车机麦 / 分析链 >10 kHz 高频衰减（我方 U7 Pro 12 路基线在 10 kHz 也普遍 −11 ~ −40 dB），或该段并非工作在 16 kHz
- 需外部校准麦复核后才能定 → 未定；b0–b7（40 Hz–8 kHz）已确定约 1:1 有效
