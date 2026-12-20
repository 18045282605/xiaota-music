---
id: CON-AUDIO-029
title: STREAM_MUSIC 档位口径差异与音量映射待定
type: conclusion
status: unverified
confidence: low
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, volume, stream-music, convention]
source: 对话 2026-12-20 给原厂系统集成工程师的建议（与现有 db 记录对照）
evidence: []
related: [VEH-AUDIO-002, PND-AUDIO-012, PND-AUDIO-037, PND-AUDIO-047, CON-AUDIO-030]
owner: 原厂系统集成工程师
---

# 结论：STREAM_MUSIC 档位建议口径与 db 记录不一致，待实车复核

建议原文称「`STREAM_MUSIC` 只有 15 档，UI 0–100 必须做确定性映射并写进契约，别让两套代码各自折算；切音量/切档平滑 130ms」。

## 与现有记录的对照

- **建议原文 / 旧知识库口径**：`knowledge/03` §1 写「`STREAM_MUSIC` 最大 15 档，UI 0–100 必须自映射」；`knowledge/02` §5 写「`STREAM_MUSIC` 只有 15 档」；`docs/AURORA-06_总体方案_v1.0.md` §2 也写最大 15 档。
- **db 现有记录**：`VEH-AUDIO-002` 写「媒体音量 `6`（**AudioManager max 39；dumpsys zone max 15 不要混用**）」；`PND-AUDIO-012` 记实车 `STREAM_MUSIC` 音量 = 12；`PND-AUDIO-037` 使用 `STREAM_MUSIC=13`。若不是 15 档上限，上述 12 / 13 档读数也说明不能按 15 档上限直接折算。
- **判断**：db 证据指向 `AudioManager` 的 `STREAM_MUSIC` 上限可能是 **39**，而 **15** 是 `dumpsys` 里 zone 的音量上限，两者不能混用。建议原文沿用了旧知识库口径。

## 处理

- 不覆盖 `VEH-AUDIO-002`；在实车用 `AudioManager.getStreamMaxVolume(STREAM_MUSIC)` / `getStreamVolume` 复核前，不得把“15 档”写进契约或 UI 映射。
- UI 0–100 确定性映射与 130ms 平滑属待落项，见 `PND-AUDIO-047`。
- 130ms 平滑在 `knowledge/03` §2.6 是自研调音切档口径，不等于系统 `STREAM_MUSIC` 切档已验证。
- 3DA 路径音量口径仍按 `CON-AUDIO-013`：AudioTrack `volume` 恒 1.0f，用户音量走引擎末级数字衰减（缩放会破坏 3DA magic，见 `VEH-AUDIO-002`）。

## 未决 / 备注

- 本条仅沉淀口径差异，不改写 `VEH-AUDIO-002`、`PND-AUDIO-012`、`PND-AUDIO-037`；差异总表见 `CON-AUDIO-030`。
- 待补：实车 `getStreamMaxVolume` 原始输出 + `dumpsys` zone 对照，确认后再决定是否升级为已验证结论。
