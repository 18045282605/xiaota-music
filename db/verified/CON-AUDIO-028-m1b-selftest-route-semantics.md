---
id: CON-AUDIO-028
title: M1b 自检按路由判定：2ch 合法回退 passed=true 并标 degradedReason，仅 12ch/3DA 失败为 false
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, engine, m1b, 2ch, selftest, fallback, callback, unit-test]
source: 分支 fix/m1b-selftest-route（基于 origin/feat/m1b-2ch-render-v2）；src/engine；docs/引擎契约_v1.md §3.1/§5/§6
evidence: ["src/engine/src/main/java/com/xiaota/engine/api/EngineModels.kt", "src/engine/src/main/java/com/xiaota/engine/api/AudioEngine.kt", "src/engine/src/main/java/com/xiaota/engine/android/EngineImpl.kt", "src/engine/src/test/java/com/xiaota/engine/android/EngineImplTest.kt", "src/engine/src/test/java/com/xiaota/engine/api/EngineContractV11Test.kt"]
related: [CON-AUDIO-026, CON-AUDIO-027]
owner: 引擎线
---

# 结论（2026-12-20，JVM 单测；未实机）

`EngineImpl.selfTest()` 原先固定 `passed=false`，导致工作台把合法的 2ch 回退态误报为「自检未通过」。修复后自检按当前生效路由判定：

- **2ch 已打开（含 3DA 打开失败后 `open(STEREO_2CH)` 回退、运行期 `fallbackToStereo`）**：`passed=true`；若存在 `fallbackReason`，`degraded=true`、`degradedReason=fallbackReason`，`details` 说明 2ch 是合法路由、3DA 150 包自检不适用。
- **12ch/3DA 未就绪/打开失败**（以及 2ch 自身未打开/建轨失败）：`passed=false`，`details` 写明原因。当前 M1b 阶段 `open(THREE_DA_12CH)` 明确失败。
- **降级原因保留与回调同步**：3DA 打开失败后调用方 `open(STEREO_2CH)` 成功时保留 `fallbackReason`；`onRouteChanged(status)` 快照携带 `route=STEREO_2CH` + 降级原因，但不触发 `onFallbackResync`（后者仅运行期 3DA 失败触发）。`selfTest` 读取该原因标注 `degradedReason`。
- **契约兼容**：`SelfTestReport` 末尾追加 `degraded: Boolean = false`、`degradedReason: String? = null`，旧 5 参构造与 `API_VERSION=2` 不变；契约 §3.1/§5/§6 与 `AudioEngine`/`EngineCallbacks` KDoc 同步。

## 验证

- `cd src && gradle :engine:testDebugUnitTest --no-daemon`：**76 项全过**（原 71 + 新增/更新自检路由语义 5 项）。
- 覆盖：2ch 正常打开 `passed=true, degraded=false`；2ch 运行期回退 `passed=true, degraded=true`；3DA 失败后 `open(STEREO_2CH)` 保留 `fallbackReason`（含 `onRouteChanged` 快照）且自检通过；3DA 打开失败 `passed=false`；2ch 建轨失败/未打开 `passed=false`；旧 `SelfTestReport` 构造兼容。
- 未实机：无真机/模拟器，UI 工作台实际显示与真车 12ch/3DA 自检未验证。
