---
id: PND-AUDIO-067
title: 0.2.3 P0 测量门禁 + 48k 单源 + 校准 provenance
type: pending
status: todo
confidence: high
date: 2026-12-21
updated: 2026-12-21
vehicle: R3258H241597
tags: [audio, measurement, calibration, gate, 48k, todo]
source: 附件 CarTune v2.3.1 逆向拆解摘要（CON-DSP-002/003）；docs/调音数据模型_v1.md；对话 2026-12-21
evidence: ["外部附件: 车调助手CarTune_v2.3.1_逆向拆解与技术补课总结.zip（未入库）"]
related: [CON-DSP-002, CON-DSP-003, PND-AUDIO-035, PND-AUDIO-031, CON-AUDIO-032, PND-AUDIO-068]
owner: DSP 算法工程师 / 引擎线
---

# 0.2.3 P0：测量门禁 + 48k 单源 + 校准 provenance

- 目标：在测量/数据层固化三项基础能力：①测量有效性门禁（SNR、录音时长、有效频带、重复性）；②48 kHz 单一采样率贯穿合成/分析/导出（48k 下 1 ms=48 samples，禁止 44.1/48 双轨）；③校准文件 `.cal/.txt/.frd` 解析（Sens Factor、0°/90°、2 MB 上限、sha256/provenance）。
- 当前状态：**todo**（0.2.3 DSP/测量线，未开工）；R597 现有 15 个样本缺相位/THD/SPL/LUFS、可信区 20–8000 Hz，先补门禁与 provenance，不把 provisional 数据升级为实测。
- 借鉴边界：只借 CarTune 的方法与字段设计（CON-DSP-002）；阈值用 R597/实车标定，不照抄其 SNR <4/<10、有效带 +4.5 dB、重复性 std <1.2/<2.5 等经验值；不拷贝其内置麦补偿表/源码。
- 前置条件 / 阻塞：PND-AUDIO-035 校准麦全频基线；PND-AUDIO-031 延时对齐验收；数据模型/契约字段确认（`docs/调音数据模型_v1.md`）；无外部麦/校准文件时只能标 provisional。
- 验收标准：门禁/校准解析/48k 断言单测通过；`.cal/.txt/.frd` 解析支持 Sens Factor 与 0°/90° 且记录来源 sha256；输入 44.1k 被拒绝或显式重采样到 48k 且全链一致；门禁结果写入测量记录（valid/provisional/invalid/missing），不静默升级。
