---
id: VEH-AUDIO-006
title: 座舱音频区与总线拓扑补充（zone 0/−1、导航总线）
type: interface
status: unverified
confidence: medium
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, integration, zone, bus]
source: 对话 2026-12-20 给原厂系统集成工程师的建议；knowledge/03-cockpit-audio-and-dsp.md §1
evidence: []
related: [VEH-AUDIO-001, CON-AUDIO-007, PND-AUDIO-057, PND-AUDIO-062]
owner: 原厂系统集成工程师
---

# 座舱音频区与总线拓扑补充

## 已知 / 建议口径

- 主音区为 **0**，语音助手为 **−1**；集成时别写错 zone（建议原文）。
- AudioFlinger 有 17 路 HAL 总线，`bus0_media` 与 `bus1_navigation` **物理分离**；导航播报混音不应经过本 App 的 DSP（建议原文）。
- 导航播报时 duck / pause 由系统策略决定，不压导航总线（`docs/AURORA-06_总体方案_v1.0.md` 媒体会话口径）。

## 来源与证据状态

- 上述 zone / 总线拓扑来自 `knowledge/03-cockpit-audio-and-dsp.md` §1（其来源为 2026-12-19 座舱音频总结报告与云屿旧文档），属知识库笔记，**db 内暂无原始 dumpsys / logcat 产物**，故本条记 `unverified`。
- 现有 db 的 `VEH-AUDIO-001`、`VEH-AUDIO-003` 覆盖 3DA 直出与 16ch 协议，未单列音频区与导航总线。

## 未确认点

- 普通 App 能读取/设置哪些 AudioZoneId、语音助手 zone 的实际路由行为，均未见实车日志。
- 导航播报是否会在 `bus0_media` 上产生 duck、以及在 3DA direct 输出会话中如何表现，未实测。
- 需在中断回归（`PND-AUDIO-057`）中补实车证据；取证前不得把本条当作已验证结论。
