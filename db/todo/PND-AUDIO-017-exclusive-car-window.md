---
id: PND-AUDIO-017
title: 车机独占时间窗协调（停掉抢屏探针，避免 force-stop 云屿）
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, process, verification, todo]
source: docs/引擎_真车验收清单_v1.md §4.2
evidence: []
related: [MEA-20261220-03, PND-AUDIO-016]
owner: 协调人 / 双方会话
---

# 车机独占时间窗协调

- 事实：2026-12-20 10:57–11:04 另一会话探针 `com.probe.p22` 多次 force-stop 云屿（10:57:43、10:59:05、11:04:02）；10:59:56 shell 还 `setEnabledSetting com.cloudisle.music newState=3 (DISABLED_USER)`（11:03:08 已 `pm enable --user 12` 恢复）
- 要求：下次验收前协调暂停该会话；10:57–11:04 期间 UI 自动化结果一律不作数；安静时段排听感项（12 通道逐通道回采、原厂叠加、随速三档、150 包自检、30 min 长稳）
- 取证据习惯：先在 PC 后台 `adb logcat -v time > file`（车机主缓冲只剩 ~20 s，流式抓才能拿到完整时间线）
- 当前状态：**todo**
