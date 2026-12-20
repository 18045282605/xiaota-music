---
id: PND-AUDIO-028
title: UI 不暴露 16ch（只读）；撤回 16ch 输入与 SpatialPreset 切换
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, ui, 16ch, spatial]
source: 2026-12-20 项目所有者裁决；docs/引擎契约_v1.md §3.0/§8.1
evidence: []
related: [PND-AUDIO-010, PND-AUDIO-013, CON-AUDIO-029]
owner: UI 播放核心线
---

# UI 不暴露 16ch（只读）

- **2026-12-20 裁决**：16ch 仅存在于引擎内部；UI 不暴露 16ch 输入/输出，不提供 `SpatialPreset`/16ch 切换，只保留只读状态或“不可用”说明。
- 原需求（UI 可选 16ch 输入与 DIRECT/CONCERT/CINEMA/AMBIENT）**撤回**，不再作为验收项。
- 仍需做：检查设置/实验页，移除或置灰 16ch 入口；顶栏胶囊仍只读 `EngineStatus.route` 的 12ch/2ch 文案；不展示 ch12–15 电平表或矩阵。
- 验收：UI 无 16ch 输入/输出入口；不会误触发 16ch 建轨或矩阵编辑；12ch/2ch 状态展示不受影响。
