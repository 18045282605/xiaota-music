---
id: MEA-20261220-06
title: 车机内置麦 P0#2 双路径 EQ A/B：s2 屏蔽 EQ、s1 双路径等效
type: measurement
status: verified
confidence: medium
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, eq, surround, builtin-mic, measurement]
source: 对话 2026-12-20 云屿测量线（车机内置麦 A/B）
evidence: ["外部: C:/Users/Administrator/Doubao/chats/2026-12-19/new-chat-10/avtr_measure/records/run_20261220/p0_2_builtinmic_1300/p0_2_builtinmic_analysis.json (sha256 2a327cbd131838b5058bab90377755e03b2f8a3172898c34855babd2bcd08685)", "外部: C:/Users/Administrator/Doubao/chats/2026-12-19/new-chat-10/avtr_measure/records/run_20261220/p0_2_builtinmic_1300/logcat_audiosdk_roundtrip.txt (sha256 64e0b797b54e8f603cf95333442f736479d03ee6927ff9d86807399533d582e7)", "外部: C:/Users/Administrator/Doubao/chats/2026-12-19/new-chat-18/micrec/micrec.apk (sha256 ce6020acf0efbf2a0ef5070ee472ca0ecdfe7ff43297fd3cfa36e0139cc48934)"]
related: [MEA-20261219-01, MEA-20261220-02, CON-AUDIO-004, CON-AUDIO-005, CON-AUDIO-022, PND-AUDIO-005, PND-AUDIO-006, PND-AUDIO-023]
owner: 云屿测量线
---

# 实车实测 · 2026-12-20 13:00–13:06 · 内置麦 P0 #2 双路径 A/B

## 一句话结论

**`surround=2` 下用户 9 段 EQ 写入不产生可测声学响应（两套 SDK 都是）；切到 `surround=1` 后，旧 `EqualizerManager` 路径与 `AudioControlManagerBasic` 路径写入同样值得到完全一致的声学响应（20–8 kHz 差 ≤0.12 dB）。** 之前「旧路径是 UI 镜像、只有 basic 生效」的归因不成立；P0 #2 的根因是 surround 状态门控。

## 方法

- 车机 `R3258H241597`，无人在车；桌面机 U7Pro（`Loostone PureMic U7Pro-K`）不在线，仅有蓝牙耳机麦，不能用于声学对比，故改用**车机内置麦**做同位置相对 A/B（非校准，绝对值不可用于调音；本条目只作相对比较）。
- 新增内置麦录音探针 `com.probe.micrec`（12785 B，HDB 直装 `--user 12`，`lastUpdateTime=2026-12-20 12:55:26`）：`AudioRecord(MIC, 48000, MONO, PCM16)` 录到 `files/<name>.pcm`，通过 `ContentProvider`（`content://com.probe.micrec.files/<name>`）+ `adb exec-out content read --uri ... --user 12` 二进制拉回；本轮 13 秒完整捕获 `com.probe.meas` ch0 ESS 20–20k / T=6 s / amp=24000（含前后 200–8k 标记，录音起点比播放早 1.5 s）。APK sha256 `ce6020acf0efbf2a0ef5070ee472ca0ecdfe7ff43297fd3cfa36e0139cc48934`（工程：`C:/Users/Administrator/Doubao/chats/2026-12-19/new-chat-18/micrec/`）。
- 软件写入与读回：`com.probe.audiosdk` 新版（16881 B）`seteq`（旧 `EqualizerManager` 反射）与 `seteqbasic`（`AudioControlManagerBasic` 反射），均写 `[bass0=3, superbass=0, bass=0, bassmid=0, mid=0, midtre=0, treble=0, supertreble=0, treble0=0]`，9 段 `ret=true`，读回均为 `eqParaCUSTOMIZE` bass0=3 其余 0。
- 起点快照（13:06:08 复核恢复后）：`eqMode=CUSTOMIZE, eqPara=[bass0=1, superbass=-1, bass=-1, bassmid=1, mid=1, midtre=1, treble=0, supertreble=0, treble0=0], surround=2, loudness=1, volAdaptive=0, headrest=0, spatialEffect=1, soundSim=10, specField=3, sweetSpot=0, ssAdaptive=1, smartVol=1, mediaFeature=1`；测试结束已恢复并通过 snapshot 复核为同一状态。

## 采集序列（ESS 分析：`analyze_ess.py`，1/3-oct，20–8k 为可信区）

| 录音 | surround | 写入前状态 | 写入路径 / 值 | RMS(dBFS) | 说明 |
|---|---:|---|---|---:|---|
| p02_orig | 2 | 原厂 | 无 | -18.1 | s2 原厂基线 |
| p02_old3 | 2 | 原厂 | 旧 `seteq` `[3,0,0,0,0,0,0,0,0]` | -18.1 | 读回 bass0=3 |
| p02_basic3 | 2 | 旧3 | `seteqbasic` 同值 | -18.1 | 读回同值 |
| p02_s1_orig | 1 | 切 s1；basic 恢复原厂 EQ | 无 | -16.3 | s1 原厂 EQ 基线 |
| p02_s1_old3 | 1 | s1 原厂 | 旧 `seteq` 同值 | -17.3 | 读回变 3 |
| p02_basic3_s1 | 1 | s1 原厂 | `seteqbasic` 同值 | -17.3 | 读回变 3（此条 10k+ 有异常，20–8k 正常） |

## 结果（1/3-oct 差值，20–8 kHz）

| 比较 | 均值 | 最大绝对差 | 关键频点 |
|---|---:|---:|---|
| **s2**：old3 − orig | -0.02 dB | 0.23 dB | 20–8k 全部 ≤0.23 dB，无有效变化 |
| **s2**：basic3 − old3 | +0.00 dB | 0.18 dB | 无有效变化 |
| **s1**：orig − s2 orig | -1.47 dB | 3.64 dB | 切到 s1 后原厂 EQ 被激活（20 Hz -1.41，100 Hz -3.19，8k -1.98） |
| **s1**：old3 − s1 orig | +1.85 dB | 3.86 dB | 20 Hz +3.86，40 +3.65，100 +3.08，200 +2.89，400 +1.13，500 +0.72，1k -0.06，4k +1.05，8k +1.55 |
| **s1**：basic3 − s1 orig | +1.87 dB | 3.82 dB | 与 old3 结果逐带一致 |
| **s1**：basic3 − old3 | **+0.02 dB** | **0.12 dB** | 20–8k 两路径声学等效，差在测量噪声内 |

> 高频 >10 kHz 不可靠：`p02_basic3_s1` 在 10–20k 出现 +5~+6 dB 异常跳变，`p02_old3` 在 16–20k 也有 -1.4~-2.3 dB 漂移；与 p22 b8（16k）无响应、PND-AUDIO-023 的「>10k 分析链存疑」一致，**本条目结论只覆盖 20 Hz–8 kHz**。

## 原始产物

目录：`C:/Users/Administrator/Doubao/chats/2026-12-19/new-chat-10/avtr_measure/records/run_20261220/p0_2_builtinmic_1300/`

- `p0_2_builtinmic_analysis.json`（13609 B，sha256 `2a327cbd131838b5058bab90377755e03b2f8a3172898c34855babd2bcd08685`）：6 条录音的 tau/drift/rms/31 带 dB 及全部差值。
- 6 条录音：`p02_orig.pcm/.wav`（sha256 pcm `f3c3a9829857fe3132c46b9843c25af9da849c646adc908135ae1a96bbb7d944`）、`p02_old3.pcm`（`20cb870d...fbd06`）、`p02_basic3.pcm`（`86fd30af...e39`）、`p02_s1_orig.pcm`（`06099f16...eba8`）、`p02_s1_old3.pcm`（`a9bcc81d...a315`）、`p02_basic3_s1.pcm`（`39febdff...6565`）；48 kHz mono PCM16，1248000 B/13 s，WAV 头后同数据。
- `logcat_audiosdk_roundtrip.txt`（7382 B，sha256 `64e0b797b54e8f603cf95333442f736479d03ee6927ff9d86807399533d582e7`）：13:06:5x 复跑旧 `seteq [3,0...]` → `seteqbasic [3,0...]` → `seteqbasic [1,-1,-1,1,1,1,0,0,0]` → snapshot 的原始 `AUDIOSDK:I` 日志（实际声学采集的 AUDIOSDK/MICREC 原始 logcat 在本轮采集后被系统清空，音频 PCM 与上述回放日志留存；采集时的 `DONE samples=624000` 等见对话记录）。
- 分析脚本：`C:/Users/Administrator/Doubao/chats/2026-12-19/new-chat-10/avtr_measure/analyze_p0_2_builtinmic.py`（复用 `analyze_ess.py`）。
- 实验后车机已恢复原厂快照（13:06:08 `snapshot` 读回与 12:21/12:49 一致）。

## 解释与影响

1. **P0 #2 的冲突根因不是「EqualizerManager 是镜像」**，而是 `surround=2` 下用户 EQ 不参与输出；切到 `surround=1` 后两条 SDK 路径的写入都能实时改变输出（旧路径写后不切 surround 也立即出现 +3.86 dB@20 Hz 台阶）。
2. **P0 #2 12-19 结果自洽**：原状态 s2、EQ 原值 `[1,-1,0,1,3,5,5,4,2]` 被屏蔽；写平（s2）无变化（+0.18 dB）；切 s1 才出现 s1 固有染色（+0.89 dB 均值 / 500 Hz +3 dB），不是 EQ 台阶。
3. **full2 G0/G2 口径需要修正**：G0（s2 原样 vs flat <0.16 dB）是 s2 屏蔽 EQ，不是「读回≠生效」；G2 逐段 ±3 dB 约 1:1 只可能在 s1 下测得（p22 反汇编 G2 前确有 `setSurround(1)` 调用），MEA-20261220-02 正文写的「G2 surround=2」为标注错误，需以本条修正。G1 的 s1/s3/s5/s7 相对 s2 的染色与 G3 开关结论不受影响。
4. **工程含义**：默认保持 `surround=2` 就等于屏蔽用户 9 段 EQ，也避开 s1/s3/s5/s7 的声场染色（但仍应在启动时读回并固定 s2；若切到 s1，则必须把 9 段显式写平并读回，且两者经同一 `AudioControlManagerBasic`/旧门面均可）。HYBRID 策略保留，但「启动必须写 9 段全 0」在 s2 下是冗余保险，真正的开关是 surround 取值 → 需在 PND-AUDIO-005 五态复测（s1/s2/s3/s5/s7）中钉死。
5. **限制**：内置麦未校准、单次 trial、非安静舱/非人工听感；只证明相对变化，不替代 U7Pro 校准录音；>8 kHz 不采信。