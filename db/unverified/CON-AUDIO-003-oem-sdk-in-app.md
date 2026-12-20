---
id: CON-AUDIO-003
title: 原厂 SDK 在 App 进程内是否可用（app_process 下 12 个 ohos.rpc getter 失败）
type: conclusion
status: unverified
confidence: medium
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, oem-sdk, reflection, unverified]
source: docs/真车大测试_20261220.md
evidence: ["docs/真车大测试_20261220.md"]
related: [VEH-AUDIO-001, PND-AUDIO-012]
owner: 引擎线
---

# 未验证结论

- app_process 裸跑 `/data/local/tmp/audioprobe.dex`：`getApiVersion=1.1.8.400`、`getEqualizerMode=CUSTOMIZE`（默认 CLASSIC）、EQ 段范围 −7..7、`Advanced.getSurroundMode=1` 可读
- 但 `getSoundFieldMode / getLoudnessMode / getSmartVolumeMode / getSoundSpatialEffectMode / getAvasMode / getSoundSweetSpot / getBalanceParaMax / getSoundSimulationMode / getMusicFollowMode / getHeadrestMode / getActiveNoiseReductionMode / getDefaultSoundSimulationMode` 在 app_process 抛 `UnsatisfiedLinkError: ohos.rpc.RemoteObject.nativeGetObjectHolder`

## 为什么未验证

- 以上是 `app_process` 环境的结论；**App 进程内是否可用未证**。
- 关联提醒：`CUSTOMIZE` 说明原厂 9 段可能已被写过 → 做原厂快照前先读 9 段留底。

## 升级为 verified 需要

- 在 App 进程内调用原厂 SDK 的实测 logcat + 返回结果（见 `PND-AUDIO-012`）。
