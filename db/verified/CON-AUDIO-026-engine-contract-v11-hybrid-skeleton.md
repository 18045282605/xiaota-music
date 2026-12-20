---
id: CON-AUDIO-026
title: 契约 v1.1：回调注册、HYBRID 默认、EngineImpl 骨架
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, engine, contract, api, engineimpl]
source: docs/引擎契约_v1.md（v1.1）；src/engine
evidence: ["src/engine/src/main/java/com/xiaota/engine/api/AudioEngine.kt", "src/engine/src/main/java/com/xiaota/engine/api/EngineModels.kt", "src/engine/src/main/java/com/xiaota/engine/android/EngineImpl.kt", "src/engine/src/test/java/com/xiaota/engine/api/EngineContractV11Test.kt", "src/engine/src/test/java/com/xiaota/engine/android/EngineImplTest.kt", "knowledge/02-cloudisle-playbook.md"]
related: [CON-AUDIO-004, CON-AUDIO-012, CON-AUDIO-023, PND-AUDIO-014, PND-AUDIO-036]
owner: 引擎线
---

# 结论（2026-12-20，JVM 单测；未实车）

引擎契约修订到 **v1.1**（`API_VERSION = 2`，向后兼容），补上两处与裁决 / 总体方案不一致的接口缺口，并提供 `EngineImpl` 骨架供 `:app` 联调。

## 变更

1. **回调注册机制（契约 §6）**：新增 `com.xiaota.engine.api.EngineCallbacks`（`onRouteChanged(status: EngineStatus)` / `onFallbackResync(positionUs: Long)`）与 `AudioEngine.setCallbacks(callbacks: EngineCallbacks?)`。接口方法带默认空实现，v1 既有实现（如 UI 线 FakeEngine）无需改动即可编译；未注册时仍可轮询 `status()`。`onFallbackResync` 的 `positionUs` 为微秒，供 2ch 回退后 ExoPlayer `seekTo` 回失败位置。
2. **HYBRID 默认模式**：`EngineMode` 在末尾追加 `HYBRID`（不改既有常量顺序），`EngineMode.DEFAULT = HYBRID`，`EngineStatus.engineMode` 默认值改为 `HYBRID`，与 `docs/裁决_20261220.md` 待拍板 #3 / `CON-AUDIO-004` 一致；`ENGINE_ONLY` / `FACTORY_BASE` / `FACTORY_COARSE` 保留可选。
3. **`EngineImpl` 骨架**：`com.xiaota.engine.android.EngineImpl` 按契约签名与生命周期最小实现——`open(STEREO_2CH)` 虚拟成功、`open(THREE_DA_12CH)` 明确失败并写 `fallbackReason`（AUTO 下本次进程锁 2ch，显式切路由清锁）、预设/音量/模式状态、回调触发与异常隔离、脱敏 `diagnosticsJson()`、`selfTest()` 返回 `passed=false` + 原因；尚未接 AudioTrack / Media3 / 12 路 DSP / 原厂反射，M1b 替换。
4. **16ch**：按总体方案仅内部研究项，主输出始终 12ch；契约不暴露 16ch 输入/输出接口，UI 只置灰、不提供输入能力。

## 迁移基线（云屿 484 口径修正）

- 裁决 / 既有条目中的「云屿 484」应理解为 **484 + 495/496 修补、以 496 为准**；**本引擎迁移基线为云屿 496**（`versionCode 496 / 1.9.8-own.496`）。
- 495/496 相对 484 补回了三处（484 音效页改版曾隐藏入口）：**人声平衡**（VocalRider / `#os-rider-btn`）、**AutoEQ 入口**（`#os-autoeq-btn`）、**AutoEQ 重启持久化**（启动按 `eq_auto_on` / `eq_auto_name` 恢复，开启→重启仍在→关闭恢复）。
- 迁移参考与功能清单以 496 代码口径为准（见 `knowledge/02-cloudisle-playbook.md`）；本条只补充基线口径，不改写既有 484 条目（`CON-AUDIO-004`、`CON-AUDIO-012` 等）。

## 验证

- `cd src && gradle :engine:testDebugUnitTest --no-daemon`：**42 项全过**（原 M1a 31 项 + `EngineContractV11Test` 4 项 + `EngineImplTest` 7 项），0 失败。
- 新增单测覆盖：v1 形态实现不覆写 `setCallbacks` 仍可编译、`onRouteChanged`/`onFallbackResync` 触发顺序、回调异常隔离、HYBRID 默认值、`API_VERSION = 2`、2ch/3DA 生命周期与诊断 JSON 字段。

## 适用范围 / 边界

- 证据为仓库源码与 JVM 单测（`vehicle: none`），**未实车**；3DA 真实 AudioTrack、Media3 接入、原厂 pin/restore 仍属 M1b/M1c（`PND-AUDIO-036`、`PND-AUDIO-014`）。
- `EngineImpl` 仅为契约联调骨架：2ch 不产生真实音频输出，3DA 恒失败，`applyPreset` 尚未跑三道守卫回缩。
