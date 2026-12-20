---
id: PND-AUDIO-055
title: 原厂 SDK 启动能力探测缓存与静默降级
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, oem-sdk, reflection, todo]
source: 对话 2026-12-20 给原厂系统集成工程师的建议
evidence: []
related: [CON-AUDIO-003, CON-AUDIO-020, CON-AUDIO-034, PND-AUDIO-034, PND-AUDIO-056, PND-AUDIO-059]
owner: 原厂系统集成工程师
---

# 原厂 SDK 启动能力探测缓存与静默降级

- 目标：启动时做一次原厂 SDK 能力探测并缓存——类是否存在、每个方法是否可用、返回值 / 读回结果；不可用就静默 no-op，不弹错、不崩。
- 背景：
  - `app_process` 裸跑下 12 个 `ohos.rpc` getter 抛 `UnsatisfiedLinkError`（`CON-AUDIO-003`）；
  - `com.probe.p22` App 进程内已证可写子集（`CON-AUDIO-020`）；
  - 完整 getter 矩阵仍待 `PND-AUDIO-034`；建议口径的能力分层见 `CON-AUDIO-034`；
  - 平板无 `com.huawei.hmsauto.audiocontrol`（`VEH-AUDIO-005`），探测结果应直接走 no-op / 2ch 降级。
- 当前状态：**todo 未进行**——探测封装与缓存未写。
- 注意：建议原文要求休眠唤醒后重新探测设备与原厂 SDK 状态，不能沿用休眠前缓存；缓存生命周期需与 `PND-AUDIO-059` 联动。
- 验收标准：
  - 每项记录 `类.方法 → 可用 / 异常 / 返回值`，结果回填 `PND-AUDIO-034`；
  - 不可用项静默降级，无崩溃、无弹窗；
  - 缓存命中与重新探测时机的单测 + 实车 logcat；
  - 探测不写原厂参数（只读 / 探针安全）。
