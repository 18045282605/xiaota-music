---
id: MEA-20261220-07
title: P0#2b 内置麦五态 surround 指纹与逐态 EQ 门控（s1–s7）
type: measurement
status: verified
confidence: medium
date: 2026-12-20
vehicle: R3258H241597
tags: [audio, surround, eq, builtin-mic, measurement]
source: 对话 2026-12-20 云屿测量线（内置麦五态）
evidence: ["evidence/20261220-R597/measurement/p0_2b_5modes_analysis.json (29222 B, sha256 2a363eb8af648f25532c78efb922cdfd159efb003674aa44b7dfdd73be17108a)", "外部归档: 13 条 PCM（s1_flat/s2_flat/s3_flat/s5_flat/s7_flat/s*_eq3/s*_old3，1248000 B 各）in 20261220-R597_raw.zip", "evidence/20261220-R597/measurement/logs/logcat_eq_gate_s3s5s7.txt (sha256 383296555c52cc76d514571dc9a287a528d0472e6f4b63ca075319c28d39acca)", "evidence/20261220-R597/measurement/logs/logcat_oldpath_s3s5s7.txt (sha256 64dfb6d5e5a6fc36232f0ee0401bd2904a76a68d84d82d557aeb7b5f3e2d86e1)", "evidence/20261220-R597/measurement/logs/logcat_oldpath_s5_recheck.txt (sha256 20ba23825dd88f6009d5830fc3b0c95d85f817d983f66b40c267377452a2ed21)", "外部归档: https://aka.doubaocdn.com/s/WCKHhqt1cF (20261220-R597_raw.zip, 16472232 B, sha256 c95cebb0d72435e95cd6bcb31e04ce35d4345b7a2f4b0f3db48a1c22aca209f1)"]
related: [MEA-20261220-06, CON-AUDIO-022, CON-AUDIO-023, CON-AUDIO-004, CON-AUDIO-015, PND-AUDIO-005, PND-AUDIO-014]
owner: 云屿测量线
---

# 实测记录 · 2026-12-20 13:12–13:18（车机内置麦，P0#2b 五态）

## 协议

- 车机 R3258H241597，`com.probe.meas` 12ch 3DA 扫频 `mode sweep ch0 amp=24000 T=6 f0=20 f1=20000`；`com.probe.micrec` 录 13 s 内置麦（48 kHz mono PCM16）；分析 `analyze_ess.py`。
- EQ 写平后依次 `setSurroundMode(s)`（s=1/2/3/5/7）录 `s<s>_flat`（5 条）。
- 每态再用 `AudioControlManagerBasic` 写 `[bass0=3,其余0]` 录 `s<s>_eq3`（5 条），随后 `eqflatbasic` 复原；另对 s3/s5/s7 用旧 `EqualizerManager` 写同值录 `s3/s5/s7_old3`（3 条）。
- 写入日志逐态 `ret=true`；s3/s5/s7 复核 `SNAP[after_eq_basic_write]` 读回 `bass0=3`、surround 保持 3/5/7（`logcat_eq_gate_s3s5s7.txt`）；旧路径 `EQ_WRITE BASS0(3) ret=true` + 读回（`logcat_oldpath_*`）。
- 13:16:04 / 13:18:10 最终快照已恢复原厂：`eqMode=CUSTOMIZE eqPara=[bass0=1,superbass=-1,bass=-1,bassmid=1,mid=1,midtre=1,treble=0,supertreble=0,treble0=0] surround=2 loudness=1 volAdaptive=0 headrest=0 spatialEffect=1 soundSim=10 specField=3 sweetSpot=0 ssAdaptive=1 smartVol=1 mediaFeature=1`。

## 结果 1 · 五态声场指纹（flat EQ，相对 s2_flat，20–8 kHz）

| 频点 Hz | s1 | s3 | s5 | s7 |
|---|---|---|---|---|
| 20 | −0.57 | +0.84 | +2.46 | +0.35 |
| 40 | −0.54 | +0.87 | +2.51 | +0.36 |
| 63 | −0.57 | +0.89 | +3.23 | +0.33 |
| 80 | −0.53 | +0.89 | +4.04 | +0.41 |
| 100 | −0.47 | +0.84 | +3.02 | +0.42 |
| 160 | −0.54 | +0.17 | −1.66 | −0.21 |
| 200 | −0.18 | +0.46 | −1.36 | −0.04 |
| 250 | −0.72 | −0.49 | −1.31 | −0.78 |
| 400 | +1.25 | +2.57 | +0.47 | +1.58 |
| 500 | +1.10 | +2.31 | +0.42 | +1.39 |
| 1000 | −0.22 | −0.50 | −0.15 | −0.29 |
| 2000 | +0.16 | +0.11 | +1.41 | −0.18 |
| 4000 | +0.28 | +0.01 | +4.89 | −0.59 |
| 8000 | −0.30 | −0.78 | +0.41 | −1.23 |
| 20–8k mean / max | −0.16 / 1.25 | +0.39 / 2.57 | +1.38 / 4.89 | −0.03 / 1.58 |

- 方向与外部麦 full2 G1 一致：s1/s3 抬 400–500 Hz；s5 抬低频 20–100 Hz 与 2–4 kHz（4 k +4.89）；s7 变化最小、8 k 略降。
- 幅度与 full2 不同（如 s5 低频 full2 +2.7~4.2 接近、s7 250 Hz full2 −3.8~−4.9 而内置麦仅 −0.78），系内置麦位置/指向与单次测量差异；**指纹形态可用于相对比较，不能当调音绝对值**。

## 结果 2 · EQ bass0=+3 逐态响应（相对本态 flat，20–8 kHz）

| 频点 Hz | s1 (basic) | s2 (basic) | s3 (basic) | s5 (basic) | s7 (basic) |
|---|---|---|---|---|---|
| 20 | **+3.03** | −0.01 | +0.04 | +0.01 | −0.02 |
| 31.5 | **+2.67** | −0.01 | +0.04 | +0.06 | +0.04 |
| 40 | **+2.49** | −0.01 | +0.01 | +0.01 | −0.01 |
| 63 | **+1.42** | −0.02 | +0.00 | +0.03 | −0.02 |
| 100 | +0.37 | −0.01 | +0.02 | +0.03 | +0.01 |
| 160 | +0.07 | −0.02 | +0.02 | +0.04 | +0.01 |
| ≥250 | ≈0 | ≈0 | ≈0 | ≈0 | ≈0 |
| 20–8k mean / max | +0.59 / 3.03 | −0.01 / 0.16 | +0.00 / 0.08 | +0.02 / 0.07 | −0.01 / 0.14 |

- 旧 `EqualizerManager` 路径 s3_old3 / s5_old3 / s7_old3 相对同态 flat：mean −0.02/−0.04/−0.03 dB，max 0.13/0.15/0.16 dB —— 同样无响应。
- **结论**：在 s1/s2/s3/s5/s7 五态中，用户 9 段 EQ **只有 `surround=1` 会进入后级**；`s2/s3/s5/s7` 全部屏蔽用户 EQ（两条 SDK 路径均如此）。s1 下响应集中在低频（+3.03@20 Hz、+2.49@40 Hz），与 `bass0` 段一致。

## 限制

- 内置麦未校准、非人耳位置、每态单次，20–8 kHz 相对可信；>10 kHz 与绝对声压不可用（见 MEA-20261220-06 / PND-AUDIO-023）。
- 未覆盖 `surround=0` 与其它未列出枚举；重复性（2–3 次）、手机同位置与外部校准麦复核仍待做（PND-AUDIO-005）。