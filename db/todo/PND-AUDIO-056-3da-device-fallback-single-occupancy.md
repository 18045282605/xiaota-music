---
id: PND-AUDIO-056
title: 3DA 设备选择、失败降级与单占用策略（待实车）
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, 3da, routing, occupancy, todo]
source: docs/云屿496_移交说明_v1.md（项目负责人移交）；对话 2026-12-20 给原厂系统集成工程师的建议
evidence: []
related: [VEH-AUDIO-001, CON-AUDIO-001, CON-AUDIO-002, CON-AUDIO-006, CON-AUDIO-007, CON-AUDIO-012, CON-AUDIO-013, CON-AUDIO-026, VEH-AUDIO-005, PND-AUDIO-016, PND-AUDIO-034, CON-AUDIO-030]
owner: 原厂系统集成工程师
---

# 3DA 设备选择、失败降级与单占用策略

## 已有已验证口径（需带进新 App，不重复验证）

- **设备选择**：按 `AudioDeviceInfo.address` 含 `bus10_3da_out` 查找，不写死 dev id 29（`VEH-AUDIO-001`、`CON-AUDIO-012`、`docs/裁决_20261220.md` 修订 3、引擎契约 §open）。`VEH-AUDIO-001` 记录的 `dev=29:bus10_3da_out` 是 2026-12-20 当次开机枚举值，仅作观测，不构成硬编码依据。
- **AudioTrack 音量**：保持 `1.0f`，用户音量走引擎末级数字衰减（`CON-AUDIO-013`、`VEH-AUDIO-002`）。
- **失败降级**：写包失败 / 6 s 看门狗 / 格式异常 → 本次开机锁 2ch 并通知上层，不自动反复重试（`CON-AUDIO-002`、`CON-AUDIO-006`、`CON-AUDIO-013`）。新 App 的通知接口为 `EngineCallbacks.onRouteChanged` / `onFallbackResync`（`CON-AUDIO-026`）。
- 《云屿496_移交说明_v1.md》「必须带走的坑」明确复核：**3DA dev id 29 不能写死**、**写失败 / 6s 看门狗锁 2ch**；与本条及 `VEH-AUDIO-001` 口径一致。
- **通话态**：`MODE_IN_CALL` 下系统拒绝 3DA direct 输出，通话中瞬态回退、不写 `failedThisBoot`，挂断自动重载（`CON-AUDIO-007`、`PND-AUDIO-016`）。

## 待定义 / 待实车验证

- **`audiocontrol.3da.supported=1` 预检**：先查该属性再考虑 3DA（建议原文；`knowledge/03` §1 记有该属性，db 内无原始 `getprop` 回显，先按未验证处理）。
- **写包失败 / 6 s 看门狗 / 格式异常的上层通知**：具体回调、UI 提示与不自动重试的行为需在新 App 验收。
- **3DA 单占用策略**：只在本 App 的 MediaSession 活跃播放时打开 3DA；暂停 / 失焦 / 被其他空间音频 App 抢占就释放总线并降级 2ch；避免与 QQ 车机版 / 华为音乐的全景声通路抢 `bus10_3da_out`。策略本身（抢占检测方式、释放时延、恢复时机、与通话瞬态回退的交互）尚未定义，必须实车验证，不能只靠猜。

## 当前状态

**todo 未进行**——M1c 3DA 12ch sink 已落地（JVM 验证，CON-AUDIO-031）；单占用策略未拍板、未实车。

## 验收标准

- 实车跑本 App 与 QQ 车机版 / 华为音乐全景声互抢，记录路由切换、device address、释放 / 重开日志；
- 失败锁定 2ch 后不自动重试，上层收到明确 `fallbackReason`；
- `getprop audiocontrol.3da.supported` 与设备地址日志留证；
- 暂停 / 失焦 / 抢占 / 恢复四态路由符合定义；
- 原始 logcat + 四件套（`PND-AUDIO-061`）。
