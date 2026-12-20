---
id: PND-AUDIO-006
title: G0 残留：写 CUSTOMIZE 原值→立即测→写回 未做
type: pending
status: not_tested
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, oem-sdk, eq, pending]
source: aurora06/docs/factory_dsp_overlay.md
evidence: []
related: [CON-AUDIO-005, CON-AUDIO-004]
owner: AURORA-06 线
---

# G0 残留实验

- 目标：确认 CUSTOMIZE 读回快照何时被激活（写入才激活 / 仅 UI 保存才下发 / 与后级无关）
- 当前状态：**not_tested 未实测**——full2 G0 只证“读回值 vs flat <0.16 dB”；G2 证“写入非零生效”
- 负责：AURORA-06 线（有 p22）；前置：车在线 + 先读 9 段留底（当前读回 [1,-1,-1,1,1,1,0,0,0]，与 12-19 的 [1,-1,0,1,3,5,5,4,2] 不同）
- 验收标准：写 CUSTOMIZE 原值后立即测出等效 EQ 台阶，或明确证明快照值与后级无关
