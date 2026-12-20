---
id: MEA-20261220-02
title: 实车 P0 full2 原厂 DSP 叠加对照（p22 12ch 粉噪）
type: measurement
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, dsp, oem-sdk, measurement]
source: aurora06/docs/factory_dsp_overlay.md
evidence: ["外部: /home/user/Doubao/chats/38461143341889794/aurora06/docs/factory_dsp_overlay.md", "外部: C:/Users/Administrator/AppData/Local/Temp/p22_full2.log", "外部: C:/Users/Administrator/AppData/Local/Temp/p22/analyze22.py"]
related: [CON-AUDIO-004, CON-AUDIO-005, CON-AUDIO-006, CON-AUDIO-007, CON-AUDIO-003]
owner: AURORA-06 引擎线
---

# 实测记录 · 2026-12-20 P0 full2 原厂 DSP 叠加

- 被测对象：`com.probe.p22` 3DA 12ch 直出（ENC=1001, 48k, mask 0x000B58FC, USAGE_MEDIA, setVolume 1.0）
- 实车：R3258H241597 / Android 12 / user 12；媒体音量 6→14，测后恢复 6
- 取证：车机麦 `MediaRecorder.AudioSource.MIC`；粉噪 L/R（-20 dBFS）；每项 2 trial；0.6 s 后 27 段 1/3 oct；全程 `REC silent=0`；日志 180 s
- 稳定性：临时 `pm disable-user --user 12 com.cloudisle.music`，测后 enable；`svc power stayon false` 已恢复

## 结果

- G0 原厂快照（surround=2, CUSTOMIZE `[1,-1,-1,1,1,1,0,0,0]`）vs G1 flat EQ（surround=2）：**差 <0.16 dB**
- G1 声场（flat EQ 相对 s2）：s1 400/500 Hz +2.1 dB；s3 400/500 +2.6/+2.3 dB、630–1k −1.3 dB、3.15–8k 约 −1 dB；s5 40–100 +2.7~+4.2 dB、3.15/4k +5.0 dB、2–5k 抬升；s7 160–250 −3.8~−4.9 dB、3.15–8k −2~−5.8 dB
- G2 原厂 9 段 EQ ±3 dB：b0 40 Hz +2.4/−2.5；b1 100–125 +2.9/−3.3；b2 250 ±3.0；b3 500 ±3.0；b4 1k 2.9/−3.0；b5 2k ±3.0；b6 4k 2.9/−2.9；b7 8k 2.9/−2.8；b8 16k 无显著变化
- G3 四开关 loudness/smartVolume/volumeAdaptive/headrest：0↔1 最大差 0.18–0.30 dB、频带均值 0.05–0.08 dB

## 结论 / 处置

- 结论 **HYBRID（FACTORY_IN_CHAIN）**；原厂设置已恢复并读回：surround=2, CUSTOMIZE eq=[1,-1,-1,1,1,1,0,0,0], loudness=1, smartVol=1, volAdaptive=0, headrest=0, 音量 6
- G4 SoundSimulation / G5 2ch 对照未单独跑；CUSTOMIZE 快照未生效机制、b8 高频待补测（见 PND-AUDIO-014/015/016）
