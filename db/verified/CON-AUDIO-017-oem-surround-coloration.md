---
id: CON-AUDIO-017
title: 原厂声场 s1/s3/s5/s7 在 3DA 12ch 上有 5dB 级染色
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, dsp, surround, oem-sdk]
source: aurora06/docs/factory_dsp_overlay.md
evidence: ["外部: /home/user/Doubao/chats/38461143341889794/aurora06/docs/factory_dsp_overlay.md", "外部: C:/Users/Administrator/AppData/Local/Temp/p22_full2.log"]
related: [MEA-20261220-02, CON-AUDIO-004, PND-AUDIO-026]
owner: AURORA-06 引擎线
---

# 结论

原厂声场模式确实叠加在 3DA 12ch 后级，不同模式频响差异明显（最大 5 dB 级），3DA 不是原厂 DSP bypass。

## 证据（flat EQ，相对 surround=2 的 1/3 oct 差分）

- s1：400/500 Hz 约 +2.1 dB
- s3：400/500 Hz +2.6/+2.3 dB；630–1k 约 −1.3 dB；3.15–8k 约 −1 dB
- s5：40–100 Hz +2.7~+4.2 dB；3.15/4 kHz +5.0 dB；2–5 kHz 整体抬升
- s7：160–250 Hz −3.8~−4.9 dB；3.15–8k −2~−5.8 dB
- 详见 `MEA-20261220-02`

## 边界

- 测量为稳态粉噪、车机单麦相对差分；P0 #2b 多轮重复与手机同位置复测未做（`PND-AUDIO-026`）
- 默认原厂状态暂冻结在快照 s2；调音前必须显式写定并读回
