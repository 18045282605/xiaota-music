---
id: CON-AUDIO-021
title: 16ch 3DA 实验协议已修通，但仅内部母线实验，主输出仍 12ch
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, 3da, 16ch, protocol]
source: aurora06/HANDOFF.md
evidence: ["外部: /home/user/Doubao/chats/38461143341889794/aurora06/HANDOFF.md", "外部: /home/user/Doubao/chats/38461143341889794/阿维塔06_16ch空间音频_实现交接报告.md"]
related: [VEH-AUDIO-003, CON-DSP-001, PND-AUDIO-027]
owner: AURORA-06 引擎线
---

# 结论

16ch 3DA 实验协议已实车修通：包 52,704 B、`frame1=19,840`、`frame622=0x400`、payload 从 19,936 起、`totalChans` 写 12；Flinger 丢帧 0、HAL 报错 0、MCR `chansIn=16,chansOut=12` 正常。

## 边界

- 仅作 `audio-core` 内部 16 路母线（B0–B11 + O0–O3）实验协议，不作为最终 3DA 输出；主输出保持 12ch
- 与云屿方案「统一 12ch、不用 16ch 输出」口径一致（`CON-AUDIO-012`）
