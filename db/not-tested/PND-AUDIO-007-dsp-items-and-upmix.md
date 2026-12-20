---
id: PND-AUDIO-007
title: 12 路 DSP 逐项 + 上混默认 off 未实测
type: pending
status: not_tested
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, dsp, upmix, pending]
source: docs/引擎_真车验收清单_v1.md
evidence: []
related: [CON-AUDIO-011, PND-AUDIO-014]
owner: 引擎线
---

# 12 路 DSP 逐项 + 上混默认 off

- 目标：增益 / 极性 / PEQ / 延时 / LR24 120 Hz 低音管理逐项可听辨且回采通过；改参数热更新无爆音（10 ms 平滑）
- 上混：默认 off，与 safe 档 A/B 可听辨；宽度上限 +3 dB 不越界
- 当前状态：**not_tested 未实测**——需 M1b 引擎落地 + 515+ 真车安静时段
- 验收标准：逐项回采数据 + 听辨记录齐备
