---
id: CON-AUDIO-030
title: 系统集成建议与现有 db 记录差异总表（6 项）
type: conclusion
status: unverified
confidence: medium
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, integration, discrepancy, baseline]
source: docs/云屿496_移交说明_v1.md（项目负责人移交）；对话 2026-12-20 系统集成建议；现有 db 记录
evidence: []
related: [VEH-AUDIO-001, VEH-AUDIO-002, PND-AUDIO-012, MEA-20261220-03, MEA-20261220-07, CON-AUDIO-004, CON-AUDIO-007, CON-AUDIO-012, CON-AUDIO-020, CON-AUDIO-022, CON-AUDIO-023, CON-AUDIO-026, CON-AUDIO-029, CON-AUDIO-030, CON-AUDIO-032, CON-AUDIO-033, PND-AUDIO-043]
owner: 原厂系统集成工程师
---

# 结论：建议原文与现有记录不一致项，只标注不改写

本条只做差异标注与索引，不改写任何既有条目；建议原文其余内容分别落在 `VEH-AUDIO-005/006`、`CON-AUDIO-029/032/033`、`PND-AUDIO-042…051`。其中第 5 项已按《云屿496_移交说明_v1.md》与 `CON-AUDIO-026` 核清。

| # | 主题 | 建议原文 | 现有 db / 仓库记录 | 处理 |
|---|---|---|---|---|
| 1 | 原车 CUSTOMIZE 基线 | 真基线 `[2,1,2,4,1,4,6,5,3]`，作为恢复目标 | 2026-12-20 实车快照 `[1,-1,-1,1,1,1,0,0,0]`（`VEH-AUDIO-002`、`PND-AUDIO-012` 12:25、`MEA-20261220-07` 13:18）；12-19 测前为 `[1,-1,0,1,3,5,5,4,2]`。`[2,1,2,4,1,4,6,5,3]` 来自 `knowledge/03` §3.3 的 462 真车 / 云屿 496 参考口径（移交说明 v1 点名其 9 段 / 四声场实测口径可借鉴） | 不覆盖；按当次读回快照恢复，见 `CON-AUDIO-033` |
| 2 | surround 默认 / 基线 | 基线 `surroundMode=1` | 四声场实测枚举为 `2/3/5/7`，1 为未列枚举的落点（旧口径称原车基线）且是唯一激活用户 9 段 EQ 的状态（`CON-AUDIO-022/023`、`MEA-20261220-07`）；2026-12-20 实车快照 `surround=2`；`CON-AUDIO-004`/`CON-AUDIO-023` 工程默认 pin `s2`；最终默认值待 `PND-AUDIO-005`/`PND-AUDIO-032` 拍板 | 不覆盖；恢复时须同时恢复 surround 与 9 段 EQ 原值，见 `CON-AUDIO-033`、`PND-AUDIO-032` |
| 3 | STREAM_MUSIC 档位 | 只有 15 档 | `VEH-AUDIO-002` 记 AudioManager max 39、dumpsys zone max 15「不要混用」；`PND-AUDIO-012` 记音量 12、`PND-AUDIO-037` 用 13 | 不覆盖；待实车 `getStreamMaxVolume` 复核，见 `CON-AUDIO-029`、`PND-AUDIO-047` |
| 4 | 3DA 设备 id | 不写死 dev id 29，按 address 含 `bus10_3da_out` | `VEH-AUDIO-001` 记当次枚举 `dev=29:bus10_3da_out` 并已注「按地址发现，不写死 29」；`CON-AUDIO-012`/裁决修订 3/引擎契约/移交说明 v1 的“必须带走的坑”均要求不写死 29 | 无实质冲突：保留 dev=29 为当次观测，不写死；见 `PND-AUDIO-045` |
| 5 | 云屿工程代号 / 回退壳 | 保留 `CloudIsle 496` 作回退直到 M6 | **已核清**：CloudIsle 496 = 云屿 496（`com.cloudisle.music`，versionCode 496 / `1.9.8-own.496`，minSdk 26 / target 35，测试包 sha256 `01e0278c…c7037e03`，平板 `0701205041A00540` 已装可看）；`CON-AUDIO-026` 迁移基线统一为云屿 496（484+495/496，以 496 为准），旧壳冻结只做回退与参数来源；《云屿496_移交说明_v1.md》将 496 定位为已实跑验证的“可运行参考实现 + 踩坑样本 / 行为基准 + 现成模块库”。`docs/roadmap.md` M6 仍写“云屿 484 保留回退”属旧措辞：484 只是最后一次真车大测试（R3258H241597）的基线，不是回退版本 | 口径核清：回退壳 = **云屿（CloudIsle）496**；“CloudIsle”是同一工程的英文/包名代号，不是错误代号；不覆盖历史条目；`docs/roadmap.md` M6 的 484 字样待文档线后续改正（本次不动 `docs/`）；见 `PND-AUDIO-043` |
| 6 | 通话自动恢复 3DA 归属 | 称「486 的通话自动恢复 3DA 逻辑」 | `MEA-20261220-03`、`CON-AUDIO-007`：486 冷启因车机蓝牙通话态被系统拒 3DA（失败现场），**487** 改为通话中瞬态回退、挂断 `onRouteReallowed` 自动重载；`knowledge/02` §3 版本线把「通话自动恢复 3DA」记在 486 | 不覆盖；落地按 db 证据 487 口径，见 `PND-AUDIO-046` |

## 未决 / 备注

- 回退壳代号已核清为云屿 496（CloudIsle 496）；其余差异 1–4、6 仍按各自证据保留，待下一轮实车读回 / 复核。
- 建议原文与移交说明均未附本次原始实测产物；本条及关联新条目保持 `unverified` / `todo` / `not_tested`，不写成 `verified`。
- 差异 1–3 需在下一轮实车先读回 / 复核；在此之前恢复目标一律使用「写前当次读回」。
