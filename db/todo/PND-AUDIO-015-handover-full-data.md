---
id: PND-AUDIO-015
title: 补交剩余交接数据（离线机全量 ch12_baseline / 脚本 / 短音定位记录）
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, handover, data, todo]
source: 交接回复_云屿调音_给AURORA06_20261220.md
evidence: []
related: [MEA-20261219-01, MEA-20261219-02, PND-AUDIO-004]
owner: 云屿调音/测量线
---

# 补交剩余交接数据

- 已交（对方目录 `measurements/from_cloudisle/`）：p0_2_eq_overlay_results.json、ch12_baseline_U7Pro_center_ear_subset.csv（1/3-oct 10 带子集）、ch12_baseline_meta.json、avtr_speaker_layout.json、measurement_metadata.json、target_curve_cabin10_provisional.json、room_modes_provisional.json、raw 两个 WAV（sha256 见 MEA-20261219-01）
- 未交：完整 30 带 `ch12_baseline.csv`、`results.json`、`analyze_multi.py` / `measure_all.py` 源文件 → 在离线机 DESKTOP-HMMEEES `C:\\Users\\Administrator\\Doubao\\chats\\2026-12-19\\new-chat-10\\avtr_measure\\records\\ch12_final\\`（当前不在线）
- 短音定位人工记录未做（PND-AUDIO-004）
- 当前状态：**todo**——等离线机上线 + 车在线补
