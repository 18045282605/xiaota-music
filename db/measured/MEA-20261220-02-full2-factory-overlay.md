---
id: MEA-20261220-02
title: 实车 P0 full2 原厂 DSP 叠加对照（G0–G3，p22 12ch 粉噪）
type: measurement
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, dsp, oem-sdk, measurement]
source: aurora06/docs/factory_dsp_overlay.md
evidence: ["外部: /home/user/Doubao/chats/38461143341889794/aurora06/docs/factory_dsp_overlay.md", "外部: C:/Users/Administrator/AppData/Local/Temp/p22_full2.log", "外部: C:/Users/Administrator/AppData/Local/Temp/p22/analyze22.py"]
related: [CON-AUDIO-004, CON-AUDIO-005, CON-AUDIO-014, CON-AUDIO-015, MEA-20261219-01, PND-AUDIO-005, PND-AUDIO-023, PND-AUDIO-024]
owner: AURORA-06 引擎线（实测）/ 云屿调音线（整理）
---

# 实测记录 · 2026-12-20 P0 full2 原厂 DSP 叠加（G0–G3）

- 被测对象：`com.probe.p22` 3DA 12ch 直出后级原厂 9 段 EQ / 声场 / 响度开关（ENC=1001 3DA16, 48k, mask=0x000B58FC, 12ch, 每包 44,472 B, USAGE_MEDIA, setVolume 1.0）
- 实车：R3258H241597 / Android 12 (API 31) / user 12；媒体音量 6→14，测后恢复 6
- 取证：车机麦 `MediaRecorder.AudioSource.MIC`；粉噪 L/R（ch0/ch1，−20 dBFS）；每项 2 trial；0.6 s 后 27 段 1/3-oct；全程 `REC silent=0`；日志 180 s
- 稳定性：临时 `pm disable-user --user 12 com.cloudisle.music`，测后 enable；`svc power stayon false` 已恢复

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

## G2 · 9 段 EQ 逐段 ±3 dB（surround=2，EQ 写平）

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

## 结论 / 处置

- 结论 **HYBRID（FACTORY_IN_CHAIN）**；原厂设置已恢复并读回：surround=2, CUSTOMIZE eq=[1,-1,-1,1,1,1,0,0,0], loudness=1, smartVol=1, volAdaptive=0, headrest=0, 音量 6
- G4 SoundSimulation / G5 2ch 对照未单独跑；b8 无响应原因未定（疑车机麦/分析链 >10 kHz 衰减）→ PND-AUDIO-023；CUSTOMIZE 快照未生效机制 → PND-AUDIO-006
- 该实测把 12-19「EQ 不叠加」推翻 → CON-AUDIO-004
