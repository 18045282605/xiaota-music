---
id: PND-AUDIO-001
title: 150 包启动自检未做
type: pending
status: not_tested
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, 3da, checklist]
source: docs/真车大测试_20261220.md
evidence: []
related: [CON-AUDIO-001, PND-AUDIO-011]
owner: 引擎线
---

# 150 包启动自检

- 目标：确认 3DA 起播后连续 150 包无异常。
- 当前状态：**未做**。实车仅有 66 包 / 122,298 帧 / 2.55 s / `underruns=0`、随后 −101 的旁证；**没有合法包样本/sha，12ch 采集通路未验证**。需在 485 修复看门狗误杀后上车补测。
- 验收标准：连续 150 包无 −101、无 underrun；保存合法包样本与 sha。
