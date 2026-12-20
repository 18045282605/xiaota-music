---
id: PND-AUDIO-009
title: 响度参考对照 + 随速三档未实测
type: pending
status: not_tested
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, loudness, speed, pending]
source: docs/引擎_真车验收清单_v1.md
evidence: []
related: [CON-AUDIO-013, MEA-20261220-01]
owner: 引擎线
---

# 响度参考对照 + 随速三档

- 响度：车上回采或录音与参考表对照，1 kHz −20 dBFS 立体声读数偏差 <0.1 LUFS（平板单测已过；12-20 3DA 运行中日志有 `lufs=-17.4 tp=-3.8dBTP`、2ch 空闲 `-120.0`，未做参考表对照）
- 随速：实车 0 / 60 / 100 km/h 三档切换无“音量呼吸”、档间滞回 <0.5 dB 不切、低频两层取 max（SpeedSource 未接）
- 当前状态：**not_tested 未实测**
