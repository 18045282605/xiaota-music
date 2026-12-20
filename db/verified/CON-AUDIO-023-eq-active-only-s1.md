---
id: CON-AUDIO-023
title: 用户 9 段 EQ 仅在 surround=1 生效；s2/s3/s5/s7 全部屏蔽
type: conclusion
status: verified
confidence: high
date: 2026-12-20
vehicle: R3258H241597
tags: [audio, eq, surround, oem-sdk, conclusion]
source: 对话 2026-12-20 云屿测量线（内置麦五态）
evidence: ["MEA-20261220-07", "MEA-20261220-06", "evidence/20261220-R597/measurement/p0_2b_5modes_analysis.json (29222 B, sha256 2a363eb8af648f25532c78efb922cdfd159efb003674aa44b7dfdd73be17108a)", "外部归档: https://aka.doubaocdn.com/s/WCKHhqt1cF (20261220-R597_raw.zip, 16472232 B, sha256 c95cebb0d72435e95cd6bcb31e04ce35d4345b7a2f4b0f3db48a1c22aca209f1)"]
related: [MEA-20261220-07, MEA-20261220-06, CON-AUDIO-022, CON-AUDIO-004, CON-AUDIO-005, PND-AUDIO-005, PND-AUDIO-014]
owner: 云屿测量线
---

# 结论（2026-12-20 13:12–13:18 内置麦五态实测）

**在 surround 五态 s1/s2/s3/s5/s7 中，用户 9 段 EQ 只有 `surround=1` 会改变输出；`s2/s3/s5/s7` 全部屏蔽用户 EQ，不论写 `EqualizerManager`（旧）还是 `AudioControlManagerBasic`（basic）。**

- s1 下写 `[bass0=3,其余0]`（basic）：20 Hz +3.03 dB、31.5 +2.67、40 +2.49、63 +1.42、100 +0.37、≥160 ≈0；max 3.03 dB（20–8k）。
- s2/s3/s5/s7 下同写入两路径均无响应：basic max 0.16/0.08/0.07/0.14 dB；旧路径 s3/s5/s7 max 0.13/0.15/0.16 dB；同时 logcat 每条写 `ret=true` 且读回 `bass0=3`（软件值确实变了）。
- 五态声场指纹（flat EQ 相对 s2）：s1 400/500 +1.25/+1.10；s3 400/500 +2.57/+2.31；s5 80 +4.04 / 63 +3.23 / 100 +3.02 / 4k +4.89；s7 400/500 +1.58/+1.39、8k −1.23（内置麦单次，方向与 full2 G1 一致，幅度不同）。
- 对 `CON-AUDIO-022` 的措辞修正：该条 13:00 时写「`surround=1` 等非 2 模式生效」不准确——经本次五态实测，**仅 s1** 生效，s3/s5/s7 也屏蔽；s2 屏蔽的结论不变。

## 工程含义

- HYBRID 引擎默认固定 `surround=2` 仍是最稳的「屏蔽用户 EQ + 原厂声场默认」状态；若选 s3/s5/s7 同样不必担心用户 EQ 叠加，但仍需考虑各模式自身染色（s5 低频/4k 抬升明显）。
- 若引擎/调音要使用用户 9 段 EQ 或选择 `surround=1`，必须显式写定 9 段并读回；此时用户/原厂残留 EQ 会直接叠加，写平是必要动作。
- 仍需 P0 #2b 的重复性（每态 2–3 次）、手机同位置与外部校准麦复核，以确认内置麦测得的模式指纹幅度与 >8 kHz 行为（PND-AUDIO-005 / PND-AUDIO-023）。