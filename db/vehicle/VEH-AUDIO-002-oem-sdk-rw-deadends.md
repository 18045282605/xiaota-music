---
id: VEH-AUDIO-002
title: 原厂音频 SDK 可写接口、恢复基线与死路清单
type: interface
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, oem-sdk, dsp, deadends]
source: aurora06/docs/factory_dsp_overlay.md
evidence: ["外部: /home/user/Doubao/chats/38461143341889794/aurora06/docs/factory_dsp_overlay.md", "外部: C:/Users/Administrator/AppData/Local/Temp/p22_full2.log"]
related: [CON-AUDIO-003, CON-AUDIO-004, CON-AUDIO-007, CON-AUDIO-009]
owner: AURORA-06 引擎线
---

# 原厂音频 SDK 可写接口 / 恢复基线 / 死路

## 可用接口（实测或既有探针）

- `AudioControlManagerAdvanced.setSurroundMode(1/2/3/5/7)`
- `Basic.setEqualizerMode(EqualizerMode.CUSTOMIZE, EqualizerType, -7..7)`、`setEqualizerMode(EqualizerMode)`
- `setLoudnessMode(0/1)`、`setSmartVolumeMode(0/1)`、`setVolumeAdaptiveEnable(0/1)`、`adv.setHeadrestMode(0/1)`
- 对方方案白名单（本线未逐一复测）：`SoundFieldManager.setSoundFieldMode(balance, fader)`、`setOutputSpeakersVolumeLevel` 等

## 原厂基线 / 恢复值

- `surround=2`, `eqMode=CUSTOMIZE`, `eq=[1,-1,-1,1,1,1,0,0,0]`, `loudness=1`, `smartVol=1`, `volAdaptive=0`, `headrest=0`, 媒体音量 `6`（AudioManager max 39；dumpsys zone max 15 不要混用）
- 2026-12-19 对方测前快照为 `eq=[1,-1,0,1,3,5,5,4,2]`；2026-12-20 full2 恢复后读回为 `[1,-1,-1,1,1,1,0,0,0]`，下一轮前先读一遍留底。

## 已判死路（勿重复）

- AudioEffect 挂 session 0、CustomParameterManager、IAudioControlService.get/setEffectParam、SoundEffectMasterManager、IVehicleAudio.send、/proc/asound /dev /sys/class 直通
- `setSmartVolumeMode(0)` 绕开、`setSweetSpot(1)`、`ExciterEnable` 无效
- `AudioRecord` UNPROCESSED 返回零流（录音用 `MediaRecorder.AudioSource.MIC`）
- 共享 AudioTrack 跨线程 write 返回 -3（必须在 Player 线程创建/play 并等 `playState=3`）
- `AudioTrack` 音量必须 1.0f（缩放会破坏 3DA magic）；用户音量走引擎末级衰减
- 录音权限带 `--user 12`；长测前临时 `pm disable-user --user 12 com.cloudisle.music`，否则其回前台会把探针麦置零导致 `REC silent`
