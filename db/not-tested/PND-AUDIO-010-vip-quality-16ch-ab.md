---
id: PND-AUDIO-010
title: 真会员逐档音质 + 16ch / SpatialRenderer 实车 A/B 未实测
type: pending
status: not_tested
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, quality, 16ch, pending]
source: docs/引擎_真车验收清单_v1.md；交接回复_云屿调音_给AURORA06_20261220.md
evidence: []
related: [CON-AUDIO-008, CON-AUDIO-009, CON-AUDIO-012, CON-AUDIO-010]
owner: AURORA-06 线 / 引擎线
---

# 真会员逐档音质 + 16ch A/B

- 网易/酷狗逐档真会员实测：母带 / 全景声 7.1.4 / 沉浸环绕 5.1 / 杜比 / SQ；以及 487 `tryNeFallback` 非会员优先 / `skipTrialToNext` 实车日志复现——**not_tested**
- 16ch 实验协议对方已修通，但两线主输出均始终 12ch、16ch 只做内部母线；实车 A/B 未做——**not_tested**
- 音源标签：Q003 不是真 7.1.4（c6=c7/c8=c9/c10=c11、SVD 秩 9、5.1 核心 93.3%）；Q001 是真 5.1；Q000 是 2ch；逐档/全景声验收预期按此修正。
- Media3 接入新引擎未做（对方）
