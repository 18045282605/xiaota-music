---
id: MEA-20261219-01
title: P0 #2 原厂 EQ / 声场 / 响度叠加五态录音（云屿测量线）
type: measurement
status: verified
confidence: medium
date: 2026-12-19
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, oem-dsp, eq, surround, measurement]
source: 对话 2026-12-19 晚；交接回复_云屿调音_给AURORA06_20261220.md
evidence: ["外部: measurements/from_cloudisle/raw/avtrrec_20261219_201721.wav (89.216 s, sha256 62aad2ebcde9cf10c477785772d34db655e36891a9c64f24e501bcf60904299f)", "外部: measurements/from_cloudisle/raw/avtrrec_20261219_200642.wav (34.6 s, sha256 a17ed3cc8bb4a1a4dfd711505ea0794f6442bbc2b7fc9c0c6a43607c4980825f)", "外部: measurements/from_cloudisle/p0_2_eq_overlay_results.json (sha256 4840f3d666bbdf833822f26d29e1931ebc76aa34ea65074c0cceb756f53d50a3)", "外部: measurements/from_cloudisle/measurement_metadata.json (sha256 c829b81551c8b586ee0e3b641bde4bc1d3b70688a3d97343a991d6573a1b5373)"]
related: [CON-AUDIO-004, CON-AUDIO-005, MEA-20261220-02, PND-AUDIO-005, PND-AUDIO-006]
owner: 云屿调音/测量线
---

# 实测记录 · 2026-12-19 20:16（P0 #2 原厂叠加五态）

- 被测对象：云屿 484（com.cloudisle.music）3DA 12ch 直出链路 + 原厂 SDK
- 实车 / 系统：R3258H241597 / ICHU3200E16-ADV / Android 12 (API 31) / user 12
- 取证方式：Xiaomi 15 `com.probe.phonerec`（座舱录音）48 kHz / 16-bit / mono WAV，UNPROCESSED，中心耳位固定去壳；驻车关窗空调关、背景音乐暂停、STREAM_MUSIC=6；一条 89.216 s 录音内连续 5 段

## 测量链路

- 播放：`com.probe.meas` 前台服务 PlayService，AudioTrack 12ch 3DA16（ENC=1001, 48k, mask=0x000B58FC, dev=bus10_3da_out, setVolume 1.0f），ch0 播 20–20k ESS T=6.0s amp=24000，前后 0.5 s 200–8k chirp 标记 + 0.25 s 静音（8.5 s/段）
- SDK 控制：`com.probe.audiosdk`；`EqualizerManager.setEqualizerMode(CUSTOMIZE, type, val)`、`AudioControlManagerAdvanced.setSurroundMode(int)`、`Basic.setLoudnessMode(int)`
- 解算：`analyze_multi.py`（双 chirp 标记对齐 + ppm 漂移估计 + 逆滤波）；1/3-oct 23 带 rel（相对 0.7–1.4 kHz），差分 = (rel+rms)_v − (rel+rms)_v0
- 测前快照：eqMode=CUSTOMIZE eq=[1,-1,0,1,3,5,5,4,2] surround=2 loudness=1 volAdaptive=0 headrest=0 smartVol=1 spatialEffect=1 specField=3 sweetSpot=0 ssAdaptive=1 mediaFeature=1

## 五态与结果（相对 v0）

| 段 | 状态 | drms | dtau | max abs | tau / drift / rms |
|---|---|---|---|---|---|
| v0 current | EQ [1,-1,0,1,3,5,5,4,2]，surround=2，loudness=1 | 基准 | — | — | tau −5.33 ms / drift +11.6 ppm / rms −48.4 dBFS |
| v1 eqflat | EQ 全 0（×9 写入，读回全 0），surround=2，loudness=1 | **+0.18 dB** | −0.04 ms | **−1.0 dB @2k** | −5.37 ms / +7.6 ppm / −48.3 dBFS |
| v2 eqflat + surround=1 | EQ 全 0，surround=1 | +0.89 dB | −0.58 ms | +3.0 dB @500（400 +2.5） | −5.92 ms / +2.9 ppm / −47.5 dBFS |
| v3 eqflat + surround=2 + loudness=0 | EQ 全 0，loudness=0 | +0.41 dB | −0.10 ms | +1.6 dB @250 | −5.44 ms / +6.5 ppm / −48.0 dBFS |
| v4 restored | 写回 [1,-1,0,1,3,5,5,4,2]，surround=2，loudness=1 | +1.28 dB | −0.10 ms | +2.6 dB @250 | −5.44 ms / +9.7 ppm / −47.2 dBFS |

- 整条录音有 1.1–2.8 dB 慢漂移：v4（恢复原值）相对 v0 也漂 +1.28 dB，所以 v2 的 +0.89 / +3.0@500 被污染、未钉死
- v1 若原值 EQ 生效，1k/2k/4k/8k 应出现约 −3/−5/−5/−4 dB 台阶 → 实际没有（只写 0 无变化）

## 重要更正（2026-12-20 晚）

- 与 AURORA-06 线 full2（MEA-20261220-02）对照后：本次「写 0 无变化」**不能**推出“原厂 EQ 不叠加”，原结论已撤回 → 见 CON-AUDIO-004 / CON-AUDIO-005
- 原因：当时后级本就近 default/flat（读回快照未生效），只写 0 等于没改；未做「写非零」对照 → 方法缺陷
- 2026-12-20 源码复核补强：本次 `com.probe.audiosdk` 走的是 `EqualizerManager.setEqualizerMode(EqualizerMode, EqualizerType, int)`（可能只是状态门面）；12-20 p22 full2 的 `writeBand2` 走 `AudioControlManagerBasic.setEqualizerMode(EqualizerMode,EqualizerType,int)` 才有 1:1 响应。两份日志的 `ret=true` 不矛盾，是入口不同。证据见 CON-AUDIO-005「源码级定位」与 PND-AUDIO-006。
- 全量 23 带数值（v0–v4 的 rel / band_diff）见 p0_2_eq_overlay_results.json

## 处置 / 下一步

- 原厂状态改为启动显式 pin + 退出恢复（CON-AUDIO-004 / PND-AUDIO-014）
- P0 #2b surround 复测（s1/s2/s3/s5/s7 各 2–3 次重复）待车在线，见 PND-AUDIO-005
