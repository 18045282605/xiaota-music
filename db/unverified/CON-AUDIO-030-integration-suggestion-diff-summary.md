---
id: CON-AUDIO-030
title: 系统集成建议与现有 db 记录差异总表（6 项）
type: conclusion
status: unverified
confidence: low
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, integration, discrepancy, baseline]
source: 对话 2026-12-20 给原厂系统集成工程师的建议（与现有 db 记录对照）
evidence: []
related: [VEH-AUDIO-001, VEH-AUDIO-002, PND-AUDIO-012, MEA-20261220-03, MEA-20261220-07, CON-AUDIO-004, CON-AUDIO-007, CON-AUDIO-012, CON-AUDIO-023, CON-AUDIO-026, CON-AUDIO-027, CON-AUDIO-028, CON-AUDIO-029]
owner: 原厂系统集成工程师
---

# 结论：建议原文与现有记录不一致项，只标注不改写

本条只做差异标注与索引，不改写任何既有条目；建议原文其余内容分别落在 `VEH-AUDIO-005/006`、`CON-AUDIO-027/028/029`、`PND-AUDIO-042…051`。

| # | 主题 | 建议原文 | 现有 db / 仓库记录 | 处理 |
|---|---|---|---|---|
| 1 | 原车 CUSTOMIZE 基线 | 真基线 `[2,1,2,4,1,4,6,5,3]`，作为恢复目标 | 2026-12-20 实车快照 `[1,-1,-1,1,1,1,0,0,0]`（`VEH-AUDIO-002`、`PND-AUDIO-012` 12:25、`MEA-20261220-07` 13:18）；12-19 测前为 `[1,-1,0,1,3,5,5,4,2]`。`[2,1,2,4,1,4,6,5,3]` 来自 `knowledge/03` 的 462 旧记录 | 不覆盖；按当次读回快照恢复，见 `CON-AUDIO-028` |
| 2 | surround 默认 / 基线 | 基线 `surroundMode=1` | 2026-12-20 实车快照 `surround=2`；`CON-AUDIO-004`/`CON-AUDIO-023` 工程默认 pin `s2`；最终默认值待 `PND-AUDIO-005`/`PND-AUDIO-032` 拍板 | 不覆盖；见 `CON-AUDIO-028`、`PND-AUDIO-032` |
| 3 | STREAM_MUSIC 档位 | 只有 15 档 | `VEH-AUDIO-002` 记 AudioManager max 39、dumpsys zone max 15「不要混用」；`PND-AUDIO-012` 记音量 12、`PND-AUDIO-037` 用 13 | 不覆盖；待实车 `getStreamMaxVolume` 复核，见 `CON-AUDIO-029`、`PND-AUDIO-047` |
| 4 | 3DA 设备 id | 不写死 dev id 29，按 address 含 `bus10_3da_out` | `VEH-AUDIO-001` 记当次枚举 `dev=29:bus10_3da_out` 并已注「按地址发现，不写死 29」；`CON-AUDIO-012`/裁决修订 3/引擎契约均按地址查找 | 无实质冲突：保留 dev=29 为当次观测，不写死；见 `PND-AUDIO-045` |
| 5 | 云屿工程代号 / 回退壳 | 保留 `CloudIsle 496` 作回退直到 M6 | 通用名为「云屿」（`com.cloudisle.music`）；`CON-AUDIO-026` 迁移基线统一为云屿 496（484+495/496，以 496 为准）；`docs/roadmap.md` M6 仍写「云屿 484 保留回退」 | 不覆盖；名称用「云屿」；回退版本 496 vs 484 待对齐，见 `PND-AUDIO-043` |
| 6 | 通话自动恢复 3DA 归属 | 称「486 的通话自动恢复 3DA 逻辑」 | `MEA-20261220-03`、`CON-AUDIO-007`：486 冷启因车机蓝牙通话态被系统拒 3DA（失败现场），**487** 改为通话中瞬态回退、挂断 `onRouteReallowed` 自动重载；`knowledge/02` §3 版本线把「通话自动恢复 3DA」记在 486 | 不覆盖；落地按 db 证据 487 口径，见 `PND-AUDIO-046` |

## 未决 / 备注

- 建议原文未附原始实测产物，本条及关联新条目均为 `unverified` / `todo` / `not_tested`，不写成 `verified`。
- 差异 1–3 需在下一轮实车先读回 / 复核；在此之前恢复目标一律使用「写前当次读回」。
