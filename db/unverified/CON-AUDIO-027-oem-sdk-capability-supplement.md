---
id: CON-AUDIO-027
title: 原厂 SDK 能力矩阵补充（建议口径，待复核）
type: conclusion
status: unverified
confidence: low
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, oem-sdk, reflection, capability]
source: 对话 2026-12-20 给原厂系统集成工程师的建议（未实测复核）
evidence: []
related: [CON-AUDIO-003, CON-AUDIO-020, VEH-AUDIO-002, PND-AUDIO-034, PND-AUDIO-044, PND-AUDIO-024]
owner: 原厂系统集成工程师
---

# 结论（建议口径，未获原始实测产物复核）

建议原文把原厂 SDK 可用面分成三类：

- **已实测可写（建议原文口径）**：`setSurroundMode(2/3/5/7)`、`EqualizerManager` 10 种模式与 `CUSTOMIZE` 9 段 −7..+7、`SoundFieldManager` balance/fader、`setHeadrestMode`、`setSoundSimulationMode`、`setMusicFollowMode`、`setLoudnessMode`、`setSmartVolumeMode(1)` 等。
- **不要当可用**：`ExciterManager`、`setEffectiveSpot(1)`、`setSwitchStatus` 返回 false 或空 profile。
- **效果待验、默认关**：`setAppEffectParam` 只返回 true，实际声学效果未验。

## 与现有 db 证据的对照

- **已验证子集（CON-AUDIO-020）**：App 进程内反射可用 `setSurroundMode(1/2/3/5/7)`、`setEqualizerMode(CUSTOMIZE, EqualizerType, −7..+7)`（9 段 getter 读回可用）、`setLoudnessMode(0/1)`、`setSmartVolumeMode(0/1)`、`setVolumeAdaptiveEnable(0/1)`、`adv.setHeadrestMode(0/1)`。
- **VEH-AUDIO-002**：`SoundFieldManager.setSoundFieldMode(balance, fader)` 与 `setOutputSpeakersVolumeLevel` 标注为「对方方案白名单，本线未逐一复测」；死路清单含 `setSmartVolumeMode(0)` 绕开、`ExciterEnable` 无效。
- **knowledge/03 §3.3**（462 真车 / probe16 口径，db 内无对应原始产物）另记：`EqualizerManager` 10 种模式、`EqualizerType` 单段写回、`SoundFieldManager.setSoundFieldMode`、`setSpecifiedSoundFieldMode(4/3)`、`MediaAudioFeatureManager`、`setHeadrestMode(1/0)`、`setSoundSimulationMode(9/10)`、`setMusicFollowMode(1/0)`、`SoundSweetSpotManager.setAdaptiveEnable`、`Basic.setSoundSimulationVolume`、`Basic.setSmartVolumeMode(1)` 返回 true / 写 0 返回 false、`SoundEffectMasterManager.setSwitchStatus` true 但 profile 为空、`ExciterManager` false、`AppSoundEffectManager.setAppEffectParam` 返回 true 但效果待验。
- **注意措辞差异**：`CON-AUDIO-020` 记 `setSmartVolumeMode(0/1)` 可写，而 `knowledge/03` / `knowledge/07` 记写 0 返回 false；两处按各自证据保留，待 `PND-AUDIO-034` 统一复核。
- **读接口仍未知**：12 个 `ohos.rpc` getter 在 App 进程内是否可用仍未证（`CON-AUDIO-003` / `PND-AUDIO-034`）；不能由「写接口可用」推导「读回可用」。

## 适用范围 / 边界

- 本条仅沉淀建议口径；除 `CON-AUDIO-020` 已验证子集外，其余项目在 db 中均无本次原始 logcat / 返回值证据，故保持 `unverified`。
- 落地前的启动能力探测与静默降级见 `PND-AUDIO-044`；逐项矩阵复核见 `PND-AUDIO-034`；`SoundSimulation` 相关未单独跑测见 `PND-AUDIO-024`。
