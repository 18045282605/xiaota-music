---
id: MEA-20261220-02
title: AURORA-06 线 full2 原厂 DSP 叠加实测（G0–G3）
type: measurement
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, oem-dsp, eq, surround, measurement]
source: aurora06/docs/factory_dsp_overlay.md（AURORA-06 线）
evidence: ["外部: aurora06/docs/factory_dsp_overlay.md", "外部: 交接_给测量对话_阿维塔06音频探索大总结_20261220.md"]
related: [CON-AUDIO-004, CON-AUDIO-005, CON-AUDIO-022, MEA-20261219-01, MEA-20261220-06, CON-AUDIO-014, CON-AUDIO-015, PND-AUDIO-005]
owner: AURORA-06 线
---

> ⚠ **2026-12-20 13:00 标注修正（MEA-20261220-06 / CON-AUDIO-022）**：G2 逐段 ±3 dB 1:1 的测量实际发生在 **surround=1**（p22 反汇编 G2 前有 `setSurround(1)`）；原文「G2 surround=2」标注错误。`surround=2` 下实测两套 SDK 路径的 EQ 写入均无可测响应；G0 的 <0.16 dB 是 s2 屏蔽用户 EQ 的结果，不是「读回≠生效」。G1/G3 结论不变。

# 实测记录 · 2026-12-20（full2 原厂 DSP 叠加）

- 被测对象：3DA 12ch 直出后级原厂 9 段 EQ / 声场 / 响度开关
- 实车：R3258H241597 / Android 12 (API 31)
- 取证方式：AudioTrack → bus10_3da_out（ENC=1001 3DA16, 48k, mask=0x000B58FC, 12ch, 每包 44,472 B, setVolume(1.0f)）；粉噪 L/R（ch0/ch1，−20 dBFS），每项 2 次取平均，稳定段 0.6 s 后 1/3-oct 分析

## G0 · 原厂快照 vs EQ 写平

- 原厂快照：surround=2、eqMode=CUSTOMIZE、读回 [1,-1,-1,1,1,1,0,0,0]、loudness=1、smartVol=1、volAdaptive=0、headrest=0
- G0_orig vs G1_s2（flat EQ, surround=2）：差值 **< 0.16 dB**，无可辨识差异

## G1 · 声场模式（flat EQ，相对 G1_s2）

| surround | 实测频响指纹 |
|---|---|
| s1 | 400/500 Hz 约 **+2.1 dB** |
| s3 | 400/500 Hz **+2.6 / +2.3 dB**；630 Hz–1 kHz 约 **−1.3 dB**；3.15–8 kHz 约 **−1 dB** |
| s5 | 40–100 Hz **+2.7 ~ +4.2 dB**；3.15/4 kHz **+5.0 dB**；2–5 kHz 整体抬升 |
| s7 | 160–250 Hz **−3.8 ~ −4.9 dB**；3.15–8 kHz **−2 ~ −5.8 dB** |

## G2 · 9 段 EQ 逐段 ±3 dB（实际 surround=1，EQ 写平；原文写 s2 为标注错误）

| 段 | 标称中心 | +3 dB 实测 | −3 dB 实测 |
|---|---|---|---|
| b0 | 低音（峰值约 40 Hz） | +2.4 dB | −2.5 dB |
| b1 | 约 100–125 Hz | +2.9 dB | −3.3 dB |
| b2 | 约 250 Hz | +3.0 dB | −3.0 dB |
| b3 | 约 500 Hz | +3.0 dB | −3.0 dB |
| b4 | 约 1 kHz | +2.9 dB | −3.0 dB |
| b5 | 约 2 kHz | +3.0 dB | −3.0 dB |
| b6 | 约 4 kHz | +2.9 dB | −2.9 dB |
| b7 | 约 8 kHz | +2.9 dB | −2.8 dB |
| b8 | 标称 16 kHz | 无显著变化 | 无显著变化 |

## G3 · 四开关 0↔1 差分

| 开关 | 首次差分 | 重复差分 |
|---|---|---|
| loudness | 0.18–0.30 dB | 0.05–0.08 dB |
| smartVolume | 0.18–0.30 dB | 0.05–0.08 dB |
| volumeAdaptive | 0.18–0.30 dB | 0.05–0.08 dB |
| headrest | 0.18–0.30 dB | 0.05–0.08 dB |

→ 四开关稳态下无显著影响（≤0.3 dB）

## 备注

- G4（SoundSimulation）/ G5（普通 2ch 对照）未跑，结论不依赖
- b8 无响应原因未定（疑车机麦/分析链高频衰减）→ CON-AUDIO-014
- 该实测把 12-19「EQ 不叠加」推翻 → CON-AUDIO-004
