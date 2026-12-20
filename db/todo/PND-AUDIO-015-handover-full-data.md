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
- 2026-12-20 12:xx 更新：离线机 DESKTOP-HMMEEES 已在线（本机），`records\ch12_final\` 下完整 30 带 `ch12_baseline.csv`（2725 B，sha256 `d08e0625160a58745ba1ec5967ebb85d3312869ed464f02fbd04bb2888cf7869`，12 通道 × 38 频带）、`results.json`（17667 B，sha256 `f1e1dd60d5bbf33ba5b51753f1dcdee0613e66931eb4a66feebefa583ae7545b`）、`analyze_multi.py`（sha256 `bdb474a633bb894ae1056682bf80c2edb30a50f67b642fc9f43c219d0539679b`）、`measure_all.py`（sha256 `da28c18815cdbd9b26d6c8b0378bc6c2af902f54a2908e977a42257836604852`）及原始 WAV/`results.json` 均已定位；`records/` 共约 181.7 MB（大文件不入库，需定共享归档位置）。
- 当前状态：**todo**——数据已在本机定位，待同步/归档到可跨环境访问的位置并在 db 登记。
