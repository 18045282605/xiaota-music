---
id: VEH-AUDIO-004
title: 测量数据目录与 from_cloudisle 交付格式
type: interface
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, measurement, data-format]
source: 交接回复_云屿调音_给AURORA06_20261220.md
evidence: ["外部: /home/user/Doubao/chats/38461143341889794/measurements/from_cloudisle/", "外部: /home/user/Doubao/chats/38461143341889794/measurements/README.md", "外部: /home/user/Doubao/chats/38461143341889794/交接回复_云屿调音_给AURORA06_20261220.md"]
related: [PND-AUDIO-017, PND-AUDIO-018, PND-AUDIO-021]
owner: 测量线 / AURORA-06 引擎线
---

# 测量数据目录与 from_cloudisle 交付格式

## 已交付（`measurements/from_cloudisle/`，9 文件 + 2 WAV）

- `raw/avtrrec_20261219_201721.wav`：P0 #2 五状态连续录音 89.216 s，48k mono PCM16（Xiaomi 15）
- `raw/avtrrec_20261219_200642.wav`：ch0 单段扫频 34.6 s（手机 ch0 交叉验证）
- `p0_2_eq_overlay_results.json`：v0–v4 24 个 1/3 oct 带 rel / 差分 / tau / drift / rms
- `ch12_baseline_U7Pro_center_ear_subset.csv`：12 路 U7 Pro 中心耳位 ESS 基线子集（63–10k 十带；ch4 仅 1 次有效、ch3 LFE 复测不一致）
- `ch12_baseline_meta.json`、`measurement_metadata.json`
- `avtr_speaker_layout.json`：provisional=true、physical 全 TBD、delay 来自 U7 Pro 中心耳位（只可作解析器测试输入，**不是调音值**）
- `target_curve_cabin10_provisional.json`：60 +1.80 / 90.3 +1.37 / 118.3 +1.07 / 149.1 +0.71 / 230 0 / 480 0 / 910 +0.12 / 2000 0 / 3600 −0.39 / 14000 +0.22；preamp −0.90 dB，限幅 −1.0 dBFS
- `room_modes_provisional.json`：90.3/118.3/149.1 Hz 几何估算，非实测

## 缺失

- 短音定位人工记录 / 12 路→25 喇叭物理映射（`physical` 全 TBD）
- 完整 30 带 `ch12_baseline.csv`、`results.json`、`analyze_multi.py`/`measure_all.py` 在离线机 `DESKTOP-HMMEEES`（`C:\Users\Administrator\Doubao\chats\2026-12-19\new-chat-10\avtr_measure\`）
- P0 #2b surround 多轮复测

## 通道顺序

`ch0..ch11 = FL,FR,FC,LFE,BL,BR,SL,SR,TFL,TFR,TBL,TBR`；48 kHz；mask `0x000B58FC`
