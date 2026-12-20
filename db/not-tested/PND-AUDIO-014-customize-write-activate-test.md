---
id: PND-AUDIO-014
title: 原厂 CUSTOMIZE 写入后立即测（G0 残留）
type: pending
status: not_tested
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, oem-sdk, eq, measurement]
source: 交接回复_云屿调音_给AURORA06_20261220.md
evidence: []
related: [CON-AUDIO-007, MEA-20261220-02]
owner: AURORA-06 引擎线
---

# 原厂 CUSTOMIZE 写入后立即测

- 目标：确认读回快照值何时会应用到后级（写回才激活 / UI 保存才下发 / 仅特定模式）。
- 当前状态：未做。
- 方法：设定 `CUSTOMIZE [1,-1,-1,1,1,1,0,0,0]` → 立即测 3DA 粉噪/扫频 → 写回并读取。
- 前置：车机 R3258H241597 在线。
