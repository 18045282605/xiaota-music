---
id: CON-AUDIO-022
title: surround=2 屏蔽用户 9 段 EQ；s1 双 SDK 路径写入等效
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, eq, surround, oem-sdk, conclusion]
source: 对话 2026-12-20 云屿测量线（内置麦 A/B）
evidence: ["evidence/20261220-R597/measurement/p0_2_builtinmic_analysis.json (13609 B, sha256 2a327cbd131838b5058bab90377755e03b2f8a3172898c34855babd2bcd08685)", "MEA-20261220-06", "evidence/20261220-R597/measurement/logs/logcat_audiosdk_roundtrip.txt (sha256 64e0b797b54e8f603cf95333442f736479d03ee6927ff9d86807399533d582e7)", "外部归档: https://aka.doubaocdn.com/s/WCKHhqt1cF (20261220-R597_raw.zip, 16472232 B, sha256 c95cebb0d72435e95cd6bcb31e04ce35d4345b7a2f4b0f3db48a1c22aca209f1)"]
related: [MEA-20261220-06, MEA-20261220-07, CON-AUDIO-023, MEA-20261220-02, MEA-20261219-01, CON-AUDIO-004, CON-AUDIO-005, PND-AUDIO-005, PND-AUDIO-006]
owner: 云屿测量线
---

> **2026-12-20 13:18 措辞修正（CON-AUDIO-023 / MEA-20261220-07）**：五态 s1/s2/s3/s5/s7 实测表明，用户 9 段 EQ **仅 `surround=1` 生效**；`s2/s3/s5/s7` 全部屏蔽（basic 与旧路径均无响应）。本条正文中的「`surround=1` 等非 2 模式」应理解为仅 s1；其余结论不变。

# 结论（2026-12-20 13:00 实测，修订 CON-AUDIO-005）

**用户 9 段 EQ 是否进入后级由 `surround` 状态门控，而不是由 `EqualizerManager` 还是 `AudioControlManagerBasic` 入口决定：**

1. **`surround=2`**：写 `[bass0=3,0,...]` 无论走旧 `EqualizerManager.setEqualizerMode` 还是 `AudioControlManagerBasic.setEqualizerMode`，20–8 kHz 均无可测变化（old3−orig 均值 −0.02 dB / max 0.23；basic3−old3 均值 0 / max 0.18）。读回快照两者都变 bass0=3，但输出不变。（后续 MEA-20261220-07 证明 s3/s5/s7 同样屏蔽，仅 s1 生效。）
2. **`surround=1`**：旧路径与 basic 路径写同一值得到同样响应（basic3−old3：均值 +0.02 dB / max 0.12 dB @20–8k）；相对原厂 EQ，20 Hz +3.86 dB、40 Hz +3.65、100 Hz +3.08、200 Hz +2.89、400 Hz +1.13、1 kHz −0.06、4 kHz +1.05、8 kHz +1.55。旧路径不需要切 surround 即实时生效。
3. **修正确认**：`EqualizerManager` 路径**不是** UI 镜像；`CON-AUDIO-005` 的「读回≠后级生效 / 只有 basic 生效」归因被推翻，保留为历史并标记被本条取代。12-20 12:49 的 basic 软件读回往返只证 API 返回，未证声学；本条首次在声学上做了双路径 A/B。
4. **解释 full2**：`MEA-20261220-02` 的 G0（s2 原样 vs flat <0.16 dB）是因为 **s2 屏蔽用户 EQ**；G2 逐段 ±3 dB 1:1 只可能在 s1 状态下测得（p22 反汇编 G2 前有 `setSurround(1)`，原文标注「G2 surround=2」应修正）。G1（s1/s3/s5/s7 相对 s2 的声场染色）和 G3 开关结论不受影响。

## 工程影响

- 引擎默认固定 `surround=2` 时，用户 9 段 EQ 与 s1/s3/s5/s7 的声场染色都被绕开；启动只需**读回并固定 surround=2**（9 段写平可保留为冗余保险，但必须知道 s2 下写入不会改变输出）。
- 若选择 `surround=1`（五态中唯一激活用户 EQ 的模式），必须把 9 段显式写平并读回；两条 SDK 入口均可写，但优先统一用 `AudioControlManagerBasic`。s3/s5/s7 同样屏蔽用户 EQ，但各自有声场染色（见 CON-AUDIO-023 / MEA-20261220-07）。
- `HYBRID / FACTORY_IN_CHAIN`（CON-AUDIO-004）的原则仍成立（原厂 DSP 在链路上且可经 SDK 控制），但「必须防原厂 EQ 叠加」的前提只在非 s2 surround 下成立；**s1/s2/s3/s5/s7 的完整取舍得由 P0 #2b 五态复测定**（PND-AUDIO-005）。
- 本结论仅覆盖相对频响 20 Hz–8 kHz：车机内置麦未校准、单次试验、>10 kHz 有异常（见 MEA-20261220-06 / PND-AUDIO-023），绝对调音值仍待 U7Pro 校准麦复核。