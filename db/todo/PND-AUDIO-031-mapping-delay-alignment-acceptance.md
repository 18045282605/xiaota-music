---
id: PND-AUDIO-031
title: 12 路→25 喇叭映射与延时对齐验收闭环（跨两线，受控复测前不得回填）
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, 3da, localization, delay, alignment, todo]
source: 交接_给测量对话_阿维塔06音频探索大总结_20261220.md；PR #2 ERRATA
evidence: ["https://github.com/18045282605/xiaota-music/pull/2"]
related: [PND-AUDIO-004, PND-AUDIO-035, MEA-20261219-02, CON-AUDIO-012]
owner: 云屿调音线 / AURORA-06 线（待拍板）
---

# 12 路→25 喇叭映射与延时对齐验收闭环

- 目标：完成 12 个 3DA 通道到 25 只物理喇叭的映射，并把 `avtr_speaker_layout.json` 的 `physical` / `delay_ms` 从 TBD 回填；明确延时对齐的验收口径与两线分工。
- 当前状态：**todo（输入材料已降级）**——PR #2（draft，未合并）里的 `MEA-20261220-08` 三点位/ESS 原始读数保留，但空间定位结论已于 2026-12-20 15:25 撤回/降级为未验证（心型手持麦朝向未控 + 原厂声场/DSP 未旁路；左后排复测与推断矛盾）。`ch10/ch11 左右对调` 不得再作为证据引用；`avtr_speaker_layout.json` 的 `physical` / `delay_ms` 仍未回填，provisional 延时表不能当最终调音值。
- 前置条件 / 阻塞：车在线 + **受控复测**（全向麦或固定支架固定朝向；原厂声场开启/旁路 A/B；左后/右后耳/后排中央同姿态；争议通道人耳逐路听辨），详见 `PND-AUDIO-004`、`PND-AUDIO-035` 与 PR #2 `ERRATA.md`；两线先就执行者与数据格式拍板。
- 验收标准：`avtr_speaker_layout.json` 所有 `physical` / `delay_ms` 不再 TBD；25 只喇叭均有归属或明确标注未接线；延时对齐结果与验收判据写入 `db/verified/` 并有**受控复测**原始产物支撑。
