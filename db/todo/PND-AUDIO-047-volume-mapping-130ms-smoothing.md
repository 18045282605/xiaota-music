---
id: PND-AUDIO-047
title: 音量 0–100 映射写入契约与 130ms 平滑
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, volume, mapping, contract, todo]
source: 对话 2026-12-20 给原厂系统集成工程师的建议
evidence: []
related: [CON-AUDIO-013, VEH-AUDIO-002, PND-AUDIO-012, PND-AUDIO-037, CON-AUDIO-029, PND-AUDIO-042]
owner: 原厂系统集成工程师
---

# 音量 0–100 映射写入契约与 130ms 平滑

- 目标：
  1. 确定 `STREAM_MUSIC` 实际档位数后，UI 0–100 做确定性映射并写进引擎 / 播放契约，避免两套代码各自折算；
  2. 切音量 / 切档平滑 130ms，避免「滋啦」和泵动。
- 前置口径冲突：建议原文与旧知识库写 `STREAM_MUSIC` 15 档；`VEH-AUDIO-002` 记「AudioManager max 39；dumpsys zone max 15 不要混用」，`PND-AUDIO-012` 实车音量 12、`PND-AUDIO-037` 用 13（见 `CON-AUDIO-029`）。先实车用 `AudioManager.getStreamMaxVolume(STREAM_MUSIC)` / `getStreamVolume` 复核，再定映射表。
- 已定硬口径：AudioTrack `volume` 恒 `1.0f`，用户音量走引擎末级数字衰减（`CON-AUDIO-013`）；3DA 音量缩放会破坏 magic（`VEH-AUDIO-002`）。
- 当前状态：**todo 未进行**——映射表未写入契约、未写代码；130ms 平滑在 `knowledge/03` §2.6 是自研调音切档口径，系统 `STREAM_MUSIC` 切档平滑未验证。
- 验收标准：
  - 实车 `getStreamMaxVolume` 原始输出留证，映射表写进契约并有单测；
  - 音量 0→100 全扫实车无「滋啦」/泵动，与系统音量条显示一致；
  - 切档 / 切音量平滑 130ms 有实车日志与听感记录；
  - 证据四件套（`PND-AUDIO-050`）。
