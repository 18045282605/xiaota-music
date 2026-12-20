---
id: PND-AUDIO-034
title: 原厂 SDK 12 个 ohos.rpc getter 在 App 进程内可用性矩阵
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, oem-sdk, reflection, getter, todo]
source: docs/真车大测试_20261220.md；aurora06/docs/factory_dsp_overlay.md
evidence: []
related: [CON-AUDIO-003, CON-AUDIO-020, PND-AUDIO-012, PND-AUDIO-014]
owner: AURORA-06 引擎线 / 云屿调音线
---

# 原厂 SDK 12 个 ohos.rpc getter 在 App 进程内可用性矩阵

- 目标：在云屿/探针 App 进程内（不是 app_process）逐个反射调用原厂音频 SDK 的读接口，确认哪些 getter 可读、哪些仍报 `UnsatisfiedLinkError`，形成能力矩阵和降级路径。
- 已知事实：app_process 下可读 `getApiVersion=1.1.8.400`、`getEqualizerMode=CUSTOMIZE`、`getSurroundMode=1`，但 12 个 `ohos.rpc` getter 失败（`CON-AUDIO-003`）；p22 App 内写接口子集已可用（`CON-AUDIO-020`），完整 getter 清单仍待逐项验证。
- 待测范围：`getEqualizerPara`、`getLoudnessMode`、`getSmartVolumeMode`、`getVolumeAdaptiveEnable`、`getHeadrestMode`、`getSoundFieldMode` 及 9 段 EQ 各段 getter（BASS0/SUPERBASS/…/TREBLE0）等，合计按 `CON-AUDIO-003` 的 12 项清单逐条销账。
- 当前状态：**todo**——HYBRID 引擎启动 pin 需要读回校验，先拿这张矩阵才知道哪些读接口能直接用。
- 验收标准：每项记录 `类.方法 → 返回值 / 异常`；可用项用于 pin 读回与恢复校验；不可用项给出降级方案（缓存/写后读回/仅用可写接口），结果写入 `db/verified/` 或 `db/unverified/`。
