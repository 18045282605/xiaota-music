---
id: PND-AUDIO-070
title: 0.2.3/后续 UI P1 12ch/16bus 调音台视图与向导
type: pending
status: todo
confidence: high
date: 2026-12-21
updated: 2026-12-21
vehicle: R3258H241597
tags: [audio, ui, rta, channel-map, wizard, todo]
source: 附件 CarTune v2.3.1 逆向拆解摘要（CON-DSP-002/004）；对话 2026-12-21
evidence: ["外部附件: 车调助手CarTune_v2.3.1_逆向拆解与技术补课总结.zip（未入库）"]
related: [CON-DSP-002, CON-DSP-004, PND-AUDIO-028, PND-AUDIO-037, PND-AUDIO-067, PND-AUDIO-068, PND-AUDIO-069]
owner: Android UI 工程师 / UI 线（DSP 参数契约由 DSP 线提供）
---

# 0.2.3/后续 UI P1：12ch/16bus 调音台视图与向导

- 目标：按 UI 线边界实现 12 逻辑通道 + 16 内部母线通道图（增益/延时/极性/静音/分频，驻车可编辑、行车只读）；1/3 oct RTA 仅作显示，叠加 CABIN10 10 段目标与误差带；历史快照叠图；A/B 旁通（等响度匹配）；向导“校准→测量→求解→三道守卫→导出”；验收单替代海报。
- 当前状态：**todo**（0.2.3 或后续 UI，未开工）；只借 CarTune 交互概念，不拷贝其 UI/资源/图标/品牌预设/FLAC；不实现假二维码、双机同步空壳；不把 DSP 参数写死在 UI（消费 TuningPreset v1.2+ 契约）。
- 前置条件 / 阻塞：PND-AUDIO-067/068/069 提供稳定测量/守卫/导出契约；PND-AUDIO-028 16ch/SpatialPreset UI 边界；PND-AUDIO-037 盲听 A/B 口径；UI 线开始 `:app/:ui/:feature` 后落地。
- 验收标准：12ch+16bus 通道图与状态与引擎一致；RTA/10 段目标/误差带可叠加；A/B 等响度可切换；向导可走通并产出 `GuardReport`；宽屏/车机横屏可用；无 CarTune 素材；截图/交互证据入库。
