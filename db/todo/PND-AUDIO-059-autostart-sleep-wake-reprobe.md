---
id: PND-AUDIO-059
title: 开机自启与休眠唤醒后重探测 3DA/原厂 SDK
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, lifecycle, autostart, todo]
source: 对话 2026-12-20 给原厂系统集成工程师的建议
evidence: []
related: [CON-AUDIO-012, CON-AUDIO-026, PND-AUDIO-055, PND-AUDIO-056, PND-AUDIO-062]
owner: 原厂系统集成工程师
---

# 开机自启与休眠唤醒后重探测

- 目标：
  1. 开机自启只走公开可用的前台服务 / MediaSession 方式；Android 12 后台启动 Activity 有限制，不依赖隐式广播唤醒界面。
  2. 休眠唤醒后重新探测 3DA 设备与原厂 SDK 状态（设备枚举可能变，类可能被回收），不能沿用休眠前的缓存。
- 关联：
  - `CON-AUDIO-012` / `docs/AURORA-06_总体方案_v1.0.md` 已定 `PlaybackService` 为前台服务 + `MediaSessionService` 口径；
  - `EngineImpl` 已有 2ch/3DA 输出实现（CON-AUDIO-027/031），但未接 Android 生命周期 / PlaybackService；
  - `PND-AUDIO-055` 的启动能力探测缓存需配合唤醒后重探测。
- 当前状态：**todo 未进行**——未实现、未在车机 / 平板验收。
- 验收标准：
  - 冷启动、ACC 断电重上、休眠唤醒三种场景自动恢复播放服务与路由；
  - 唤醒后重新探测有日志（`AudioDeviceInfo` address、原厂 SDK 类 / 方法）；
  - 不依赖隐式广播 / 后台启动 Activity；
  - 实车与平板（无 SDK / 无 3DA）均无崩溃；
  - 原始 logcat 证据（四件套，`PND-AUDIO-061`）。
