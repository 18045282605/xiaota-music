---
id: PND-AUDIO-028
title: App UI 暴露 16ch / SpatialPreset：驻车可编辑、行车只读/锁定
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, ui, 16ch, spatial]
source: 2026-12-20 项目所有者拍板；docs/引擎契约_v1.md §3.0/§8.1/§8.2
evidence: []
related: [PND-AUDIO-010, PND-AUDIO-013, PND-AUDIO-036, CON-AUDIO-029]
owner: UI 播放核心线
---

# App UI 暴露 16ch / SpatialPreset（驻车可编辑、行车只读/锁定）

- **2026-12-20 Owner 拍板**：16ch 可以暴露；保留 16ch/SpatialPreset 入口。
- 默认页显示 **12ch 输出 + 16ch 内部母线摘要**。
- **驻车可编辑**：12×16 矩阵、AUX 发送/返回、预延时、宽度。
- **行车只读/锁定**：锁深度编辑，不允许改矩阵/AUX/预延时/宽度；只保留只读状态。
- 仍不提供 16ch 音频输入/输出、不产出 16ch 包；`SpatialPreset` 映射到 AUX/矩阵预设，不新增输出路径。
- 验收：驻车可改矩阵/AUX/预延时/宽度并即时生效；行车自动锁定深度编辑；默认页 12ch 输出 + 16ch 摘要正确；无 16ch 建轨/输出。
