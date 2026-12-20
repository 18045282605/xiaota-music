---
id: PND-AUDIO-031
title: 12 路→25 喇叭映射与延时对齐验收闭环（跨两线）
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, 3da, localization, delay, alignment, todo]
source: 交接_给测量对话_阿维塔06音频探索大总结_20261220.md
evidence: []
related: [PND-AUDIO-004, MEA-20261219-02, CON-AUDIO-012]
owner: 云屿调音线 / AURORA-06 线（待拍板）
---

# 12 路→25 喇叭映射与延时对齐验收闭环

- 目标：完成 12 个 3DA 通道到 25 只物理喇叭的映射，并把 `avtr_speaker_layout.json` 的 `physical` / `delay_ms` 从 TBD 回填；明确延时对齐的验收口径与两线分工。
- 当前状态：**todo**——2026-12-20 P0 #1 阶段一（`MEA-20261220-08`）已给出三点位短音 + 后排中央 ESS：ch4/5/6/7/10/11 近端后部、ch0/1/2/9 远端前部，ch10/ch11 疑似左右对调待复核；`avtr_speaker_layout.json` 的 `physical` / `delay_ms` 仍未回填，provisional 延时表不能当最终调音值。
- 前置条件 / 阻塞：车在线 + 听音定位/回采（短音定位需人耳或空间回采）；两线先就 `PND-AUDIO-004` 的执行者与数据格式拍板。
- 验收标准：`avtr_speaker_layout.json` 所有 `physical` / `delay_ms` 不再 TBD；25 只喇叭均有归属或明确标注未接线；延时对齐结果与验收判据写入 `db/verified/` 并有原始产物支撑。