---
id: CON-AUDIO-020
title: 原厂 SDK 的 EQ/声场/响度/头枕读写可在 App 进程内反射使用（p22 子集）
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, oem-sdk, app-process, reflection]
source: aurora06/docs/factory_dsp_overlay.md
evidence: ["外部: /home/user/Doubao/chats/38461143341889794/aurora06/docs/factory_dsp_overlay.md", "外部: C:/Users/Administrator/AppData/Local/Temp/p22_full2.log"]
related: [CON-AUDIO-003, VEH-AUDIO-002, PND-AUDIO-012]
owner: AURORA-06 引擎线
---

# 结论

在普通 App 进程（`com.probe.p22`）内通过反射可成功读写以下原厂 SDK 接口：

- `setSurroundMode(1/2/3/5/7)`
- `setEqualizerMode(CUSTOMIZE, EqualizerType, -7..7)`（9 段 getter 读回可用）
- `setLoudnessMode(0/1)`、`setSmartVolumeMode(0/1)`、`setVolumeAdaptiveEnable(0/1)`、`adv.setHeadrestMode(0/1)`

## 边界

- 仅证明上述子集可用；`CON-AUDIO-003` 中 app_process 失败的 12 个 ohos.rpc getter 在 App 进程是否可用仍未证
- `CUSTOMIZE` 读回快照不等于后级生效值（见 `CON-AUDIO-005`）
