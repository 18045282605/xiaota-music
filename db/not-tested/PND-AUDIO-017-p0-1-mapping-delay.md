---
id: PND-AUDIO-017
title: P0 #1 12 路 ESS+短音定位、25 喇叭映射与延时对齐未做
type: pending
status: not_tested
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, measurement, mapping, delay]
source: 交接回复_云屿调音_给AURORA06_20261220.md
evidence: ["外部: /home/user/Doubao/chats/38461143341889794/measurements/from_cloudisle/avtr_speaker_layout.json"]
related: [MEASURE-20261220-03, VEH-AUDIO-004, PND-AUDIO-021]
owner: 测量线 / 云屿线
---

# P0 #1 12 路→25 喇叭映射与延时对齐

- 目标：12 路各 8.5 s ESS（20–20k, T=6, amp=24000）+ ch0..ch11 短音定位（1 kHz 1 s，ch3=125 Hz 1.2 s），手机连续录音，`analyze_multi.py --max-pairs 12`；回填 `avtr_speaker_layout.json` 的 `physical/delay_ms/trim_db/hpf_hz/lpf_hz`，`provisional=false`。
- 当前状态：未做；`physical` 全 TBD，现 layout 延时来自 U7 Pro 中心耳位 provisional 换算（FL 5.8/FR 5.0/FC 5.5/LFE 0/BL 2.9/BR 1.1/SL 4.9/SR 0.9/TFL 3.6/TFR 0/TBL 1.4/TBR 0 ms），**只可作解析器测试输入，不是调音值**。
- 阻塞：车机 R3258H241597 不在线（12-20 晚执行机只见平板与 MuMu）；`run_p0_1.py` 在离线机 `DESKTOP-HMMEEES`。
- 验收：25 只喇叭归属无缺路；逐通道延时加载后同点位多通道脉冲前沿误差 ≤0.1 ms。
