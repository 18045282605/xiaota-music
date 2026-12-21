---
id: PND-AUDIO-003
title: 30 分钟长稳未做
type: pending
status: not_tested
confidence: high
date: 2026-12-20
updated: 2026-12-21
vehicle: R3258H241597
tags: [audio, 3da, soak, checklist]
source: docs/真车大测试_20261220.md
evidence: []
related: [PND-AUDIO-011]
owner: 引擎线
---

# 30 分钟长稳

- 目标：3DA 12ch 连续播放 30 分钟不掉 2ch、不 underrun。
- 当前状态：未做。需先有 485（否则 8 s 就掉 2ch）。

## 2026-12-21 owner 豁免标注（仅加注，不改原文）

- 状态标注：**owner 豁免 / 不要求**（豁免日期：2026-12-21；适用范围：本轮 / 0.2.3；**不计入 NO-GO**）。
- owner 决定原文要点：30 分钟长稳与中断矩阵（RC-206、RC-601～610 等）不再作为本轮放行门槛，风险由 owner 自用承担；0.2.3 仍按现有最小集跑，这两类不得计入 NO-GO 理由。
- 原 `not_tested` 状态、原目标与证据要求均保留，仅加状态标注。
