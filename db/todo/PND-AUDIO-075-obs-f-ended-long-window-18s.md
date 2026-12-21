---
id: PND-AUDIO-075
title: OBS-F（待观测）：ENDED→下一首起播一次耗时 18.6s，其余 5 次窗口 0.42~3.71s，未归因
type: pending
status: todo
confidence: low
date: 2026-12-21
updated: 2026-12-21
vehicle: none
tags: [audio, playback, ended, resolution, sourcekit, observation, todo]
source: docs/平板复验报告_AURORA06-0.2.6_80c8d6b.md §阻塞 1 过程记录
evidence:
  - docs/平板复验报告_AURORA06-0.2.6_80c8d6b.md（sha256 79701637 · 23831 B）
  - audio_events_026.txt（14:22:23.659 paused → 14:22:42.285 started，窗口 18.6 s）
related: [PND-AUDIO-064]
owner: 待观察，暂不归因
---

# OBS-F（待观测）：ENDED→下一首起播一次耗时 18.6 s

## 记录（0.2.6 / 80c8d6b，平板复验）

- 时间点：14:22（设备时钟），ENDED→下一首起播窗口 **18.6 s**（`14:22:23.659 paused / ENDED → 14:22:42.285 piid started`）。
- 当次取证在轮询 dumpsys audio；按下播放键时下一首已起播 4.5 s，按成了「暂停」。
- 同期其余 5 次 ENDED 窗口：**0.42 / 0.51 / 2.23 / 3.28 / 3.71 s**，均在正常范围。

## 暂不作为已确认缺陷

- 仅 1 次出现，**未归因**（设备负载、网络抖动、SourceKit.play() 兜底链串行放大、MIUI 后台策略等都可能）。
- 没有稳定复现路径，不做 FAIL 结论。

## 待观察要点

- 若后续 0.2.7 / 车机波 ENDED 窗口出现 ≥2 次显著长延迟（>10s）→ 升级为 PND 待定位，重点看 `SourceKit.play()` 的 2s 预算在弱网/高负载下是否被串行放大。
- 记录每次 `advanceAfterEnded → started` 的间隔分布，建立窗口统计。

## 时间线

- 0.2.6（80c8d6b）：1 次异常记录，其余正常；**保留为待观测**，不纳入 0.2.6 放行闸门。
