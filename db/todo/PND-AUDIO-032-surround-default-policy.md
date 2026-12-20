---
id: PND-AUDIO-032
title: surround 默认状态拍板（原车当前=2；pin 后默认写定值与退出恢复）
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, dsp, surround, oem-sdk, decision, todo]
source: 交接回复_云屿调音_给AURORA06_20261220.md
evidence: []
related: [CON-AUDIO-017, CON-AUDIO-015, PND-AUDIO-005, PND-AUDIO-014]
owner: 云屿调音线 / AURORA-06 线（待拍板）
---

# surround 默认状态拍板

- 目标：确定 HYBRID 引擎启动 pin 后级时 surround 默认写定值（s1/s2/s3/s5/s7 中选哪个）、是否保留用户原车设置、退出/崩溃时如何恢复原厂快照。
- 已知事实：2026-12-20 12:21 实车快照 `surround=2`、`eqMode=CUSTOMIZE`、eq `[1,-1,-1,1,1,1,0,0,0]`；`full2` 显示原厂声场 s1/s3/s5/s7 有 5 dB 级染色（`CON-AUDIO-017`）；`CON-AUDIO-015` 仅单轮，P0 #2b 复测未做（`PND-AUDIO-005`）。
- **2026-12-20 候选**：s2 为默认候选；s5 染色最大、不建议；s1 需写平 9 段并读回。最终值待 owner 拍板，不擅自写死。
- 当前状态：**todo**——需要结合 P0 #2b 复测结果拍板默认状态与是否在 App UI 暴露。
- 验收标准：明确默认值/恢复规则并写入结论条目；HYBRID 引擎代码按结论落 pin + restore，并在实车读回校验。
