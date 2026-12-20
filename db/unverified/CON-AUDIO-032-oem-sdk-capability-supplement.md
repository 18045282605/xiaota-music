---
id: CON-AUDIO-032
title: 原厂 SDK 反射可写矩阵与 9 段/四声场实测口径（496 对照）
type: conclusion
status: unverified
confidence: medium
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, oem-sdk, reflection, capability]
source: docs/云屿496_移交说明_v1.md（项目负责人移交）；knowledge/03 §3.1–3.5；CON-AUDIO-020；VEH-AUDIO-002；MEA-20261220-07
evidence: []
related: [CON-AUDIO-003, CON-AUDIO-004, CON-AUDIO-014, CON-AUDIO-020, CON-AUDIO-022, CON-AUDIO-023, VEH-AUDIO-002, MEA-20261220-07, PND-AUDIO-024, PND-AUDIO-034, PND-AUDIO-044]
owner: 原厂系统集成工程师
---

# 结论（已按云屿 496 移交说明 v1 与既有实测对账）

《云屿496_移交说明_v1.md》（项目负责人提供，经远端 `docs/cloudisle-496-handoff` `edce16e` 读取；本地工作树未检出 `docs/`）把云屿 496 定位为「可运行参考实现 + 踩坑样本 / 行为基准 + 现成模块库」，明确值得借鉴项包含「原厂 SDK 反射可写矩阵与 9 段 / 四声场实测口径」，同时点名一批原厂死路不要重试。本条把 496 / 建议口径与 db 既有实测对齐，**不改写** `CON-AUDIO-020`、`VEH-AUDIO-002`、`CON-AUDIO-022/023`、`MEA-20261220-07` 等历史条目；证据不足的条目保持 `unverified`。

## 1. 原厂 SDK 反射可写矩阵

### 1a. db 已验证子集（App 进程内，`CON-AUDIO-020` / `VEH-AUDIO-002`）

普通 App 进程（`com.probe.p22`）内通过反射可成功读写：

- `setSurroundMode(1/2/3/5/7)`
- `setEqualizerMode(CUSTOMIZE, EqualizerType, -7..+7)`（9 段 getter 读回可用）
- `setLoudnessMode(0/1)`、`setSmartVolumeMode(0/1)`、`setVolumeAdaptiveEnable(0/1)`、`adv.setHeadrestMode(0/1)`

### 1b. 462 真车 / probe16a·16b 实测矩阵（`knowledge/03` §3.3 口径；db 无原始产物，待 `PND-AUDIO-034` 复核）

| 接口 | 结果 | 说明 |
|---|---|---|
| `setSurroundMode(2/3/5/7)` | true，读回一致 | 四声场映射见 §2；`setSurroundMode(1)` 另有 `CON-AUDIO-020` App 进程证据 |
| `EqualizerManager.setEqualizerMode` 10 种模式 | 全 true | HAL `tonecontrol.mode/value` |
| `setEqualizerMode(CUSTOMIZE, EqualizerType, −7..7)` | 462 真车 true | 单段写回 success；9 段读回可用 |
| `SoundFieldManager.setSoundFieldMode(balance, fader)` | true | balance=3 读回 3，restore 0；`VEH-AUDIO-002` 标注本线未逐一复测 |
| `setSpecifiedSoundFieldMode(4/3)` | true | 语义待标定 |
| `MediaAudioFeatureManager.setOutputSpeakersVolumeLevel(2→1)` | true | `spk.outvolume.mode` |
| `setMediaAudioFeatureMode(0/1)` | true | `audio.feature.mode` |
| `setHeadrestMode(1/0)` / `setSoundSimulationMode(9/10)` / `setMusicFollowMode(1/0)` | true | `headrest.mode` / `car.sound.simulation` |
| `SoundSweetSpotManager.setAdaptiveEnable` | true | `setEffectiveSpot(1)` 返回 false，不可当可用 |
| `Basic.setLoudnessMode(0/1)` / `setVolumeAdaptiveEnable` / `setSoundSimulationVolume(17/16)` / `setSoundPrivacyShieldMode` | true | — |
| `Basic.setSmartVolumeMode(1)` | true；写 0 返回 false | 与 `CON-AUDIO-020`「0/1 可写」措辞有差异，按各自证据保留，待 `PND-AUDIO-034` 统一复核 |
| `SoundEffectMasterManager.setSwitchStatus` | 返回 true 但 profile 为空 | 视为无效（空 profile） |
| `ExciterManager.setExciterEnable(0,1)` / `setExciterIntensity(0,50)` | false | 基线 intensity=3，别当可用 |
| `AppSoundEffectManager.setAppEffectParam` | 调用返回 true，声学效果待验 | 默认关闭，不纳入可用能力 |

- **读接口仍未知**：12 个 `ohos.rpc` getter 在 `app_process` 裸跑抛 `UnsatisfiedLinkError`（`CON-AUDIO-003`），在 App 进程内是否可用仍未证；不能由「写接口可用」推导「读回可用」。
- **噪声/保留**：`setOutputSpeakersVolumeLevel` 有效范围、`setSpecifiedSoundFieldMode` 语义、`setAppEffectParam` 效果见 `knowledge/03` §3.5 仍待实写；`SoundSimulation` 未单独跑测见 `PND-AUDIO-024`。

## 2. 9 段 EQ 与四声场实测口径

### 四声场（`setSurroundMode` 2/3/5/7）

- 映射（`knowledge/03` §3.1，CAN 2/3/4/5）：**2→纯臻原声（CAN2）、3→奢享剧院（3）、5→尊享悦耳（4）、7→沉浸影院（5）**。
- `knowledge/03` §3.1 另记：写 1 以及未列枚举 0/4/6/8/9 最终落 1（旧口径称“原车基线”）；1 也实测可写（`CON-AUDIO-020`），但 2026-12-20 实车快照为 `surround=2`（见 `CON-AUDIO-033`）。
- 五态声场指纹（`MEA-20261220-07` / `CON-AUDIO-023`，内置麦、flat EQ 相对 s2_flat，20–8 kHz）：s1 400/500 Hz +1.25/+1.10 dB；s3 400/500 +2.57/+2.31 dB；s5 63–100 Hz +3.0~+4.0 dB、4 kHz +4.89 dB；s7 变化最小、8 kHz −1.23 dB。**内置麦未校准、单次测量，只可用于相对比较，不能当调音绝对值**（`PND-AUDIO-005` / `PND-AUDIO-023`）。

### 9 段 EQ

- 频点：**62 / 125 / 250 / 500 / 1k / 2k / 4k / 8k / 16k Hz**；范围 **−7..+7**，1 档 = 1 dB；字段顺序 `BASS0, SUPERBASS, BASS, BASSMID, MID, MIDTRE, TREBLE, SUPERTREBLE, TREBLE0`（`knowledge/03` §2.2 / §3.2）。
- **门控实测（已验证）**：只有 **`surround=1`** 时用户 9 段 EQ 会进入后级；**`s2/s3/s5/s7` 全部屏蔽用户 EQ**，不论走 `EqualizerManager` 还是 `AudioControlManagerBasic`（`CON-AUDIO-022`、`CON-AUDIO-023`、`MEA-20261220-07`）。s1 下写 `[bass0=3,其余0]`：20 Hz +3.03、31.5 +2.67、40 +2.49、63 +1.42、100 +0.37 dB，≥160 Hz ≈0。
- 读回快照 ≠ 后级生效值（`CON-AUDIO-005` 历史语境；`CON-AUDIO-022` 已修正归因：s2 下写读回会变但输出不变是门控所致）。
- b8 16 kHz 无响应，待外部麦复核（`CON-AUDIO-014` / `PND-AUDIO-023`）。
- 原厂 9 段预设（CLASSIC/POPULAR/JAZZ/HUMAN/ROCK/TRADITIONAL 等）见 `knowledge/03` §3.4；BEATS/SOFT/ELECTRONIC 映射未定待复核。

## 3. 明确判死（移交说明 v1 明确不要抄；`VEH-AUDIO-002` / `knowledge/03` §3.5）

- **`AudioEffect` 挂 session 0**（Equalizer/Virtualizer/BassBoost）：API 返回 SUCCESS 但声音不变，静默 no-op。
- **`AudioSystem.setParameters` / `AudioManager.setParameters`**：返回 `"0"`/无效；`CustomParameterManager` 抛异常；raw `IAudioControlService.getCustomParameter` RemoteException。
- **horizon**：写 horizon key 返回 false；仅 adb shell `app_process` 可盲写，不属普通 App 合法能力面，不碰。
- **`/cust`**：erofs 只读且缺文件；`SoundEffectMasterManager` profile 写 `/cust` 失败；`HwCfgFilePolicy` 也不行。
- **root**：车机无 root，`su` / `ro.debuggable` 均不可用；白名单签名绕过不做（`carmediaui` 官方 QQ 都被判 fake，见 `VEH-AUDIO-005`）。
- 其它已判死：`setSmartVolumeMode(0)` 绕开、`setSweetSpot(1)`、`ExciterEnable` 无效、`/proc/asound` `/dev` `/sys/class` EACCES、`IVehicleAudio.send(MsgPackage)` SELinux denied、`AudioRecord` UNPROCESSED 零流、共享 AudioTrack 跨线程 write 返回 −3；`AudioTrack.volume` 必须 `1.0f`（缩放会破坏 3DA magic），用户音量走引擎末级衰减。

## 4. 移交说明「必须带走的坑」核对

- 3DA dev id 29 不能写死 → `PND-AUDIO-045` / `VEH-AUDIO-001`（按 `address` 含 `bus10_3da_out` 查找）。
- 写失败 / 6 s 看门狗锁 2ch → `CON-AUDIO-002` / `CON-AUDIO-006` / `CON-AUDIO-013` / `PND-AUDIO-045`。
- 平板无原厂 SDK / 无 3DA 自动降级不能崩 → `VEH-AUDIO-005` / `docs/裁决_20261220.md`。
- 应用自研调音前先 `resetToPure` 防双层 EQ → 对应 `CON-AUDIO-004` / `PND-AUDIO-014` 的 HYBRID pin/restore 口径，新 App 待实现。

## 适用范围 / 证据层级

- 本条为对账结论：`CON-AUDIO-020` / `VEH-AUDIO-002` / `CON-AUDIO-022` / `CON-AUDIO-023` / `MEA-20261220-07` 已覆盖部分是 db 已验证证据；`knowledge/03` §3.3 的其余矩阵行与移交说明口径没有新增原始 logcat，保持 `unverified`，逐项复核见 `PND-AUDIO-034`，启动探测与静默降级见 `PND-AUDIO-044`。
