---
id: PND-AUDIO-071
title: 后续 P1 导出与互操作边界（TuningPreset/3DA16 主线）
type: pending
status: todo
confidence: high
date: 2026-12-21
updated: 2026-12-21
vehicle: R3258H241597
tags: [audio, export, interop, 3da16, license, todo]
source: 附件 CarTune v2.3.1 逆向拆解摘要（CON-DSP-003/004）；对话 2026-12-21
evidence: ["外部附件: 车调助手CarTune_v2.3.1_逆向拆解与技术补课总结.zip（未入库）"]
related: [CON-DSP-003, CON-DSP-004, CON-AUDIO-021, CON-AUDIO-032, CON-AUDIO-033, PND-AUDIO-036, PND-AUDIO-069]
owner: DSP 算法工程师 / 引擎线（导出器）；Android UI 工程师 / UI 线（入口）
---

# 后续 P1：导出与互操作边界

- 目标：主线导出只做 `TuningPreset` JSON + 3DA16 44,472 B 包校验（大小/校验和/字段 round-trip）；可选 REW/CSV 调试导出由结构化 IR 直接生成，禁止从中文文案正则反解；不实现 `.jssh` 12×296 或 CTZ1/CT1；若做预设分享，自建带版本/校验和/大小上限的 schema。
- 当前状态：**todo**（后续，未开工）；CarTune 的 6 类导出/CTZ1/`.jssh` 仅作架构参考，不移植格式或代码；我们 3DA16 44,472 B 为既有金标准，CarTune 未覆盖。
- 前置条件 / 阻塞：PND-AUDIO-069 `GuardReport` 口径；PND-AUDIO-067/068 测量数据 provenance；CON-AUDIO-021/032/033 既有 12ch/16bus 契约；低配车机性能预算（互相关/FFT 需 O(n log n)/分块，避免 O(n·lag) 与 2^21 FFT 常驻）。
- 验收标准：44,472 B 3DA16 包字节级/校验和测试通过；TuningPreset JSON schema/往返/旧预设兼容测试；导出不依赖中文文案；无 `.jssh`/CTZ1 代码；延迟/性能指标在目标车机（API 31 无 root）达标并留记录；分享 schema 有版本与完整性校验。
