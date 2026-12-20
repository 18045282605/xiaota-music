---
id: VEH-AUDIO-003
title: 16ch 3DA 实验协议与 16→12 内部母线
type: interface
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, 3da, 16ch, spatial]
source: aurora06/HANDOFF.md
evidence: ["外部: /home/user/Doubao/chats/38461143341889794/aurora06/HANDOFF.md", "外部: /home/user/Doubao/chats/38461143341889794/阿维塔06_16ch空间音频_实现交接报告.md"]
related: [CON-AUDIO-021, CON-DSP-001, CON-AUDIO-001]
owner: AURORA-06 引擎线
---

# 16ch 3DA 实验协议与 16→12 内部母线

## 协议常量

- `frameSize=32 B`；HAL buffer `1647 帧`
- metadata `19,824 B + 16 B 零填充`（620 帧）；`frame1=620×32=19,840`；`frame622=0x400`
- payload 帧数偏移 `19,904`；payload 起点 `19,936`；整包 `52,704 B`
- **`totalChans` 必须写 12**；写 16 会报 `Unknown bed layout format` / `-13`
- 实车验证：Flinger 丢帧 0、HAL 报错 0、MCR `chansIn=16, chansOut=12` 正常、16 路输入有回采

## 内部母线

- B0..B11：标准 7.1.4 `FL,FR,FC,LFE,BL,BR,SL,SR,TFL,TFR,TBL,TBR`
- O0/O1 = Front Wide L/R；O2/O3 = Overhead Ambience L/R
- `SpatialRenderer` 16→12；`DIRECT` 下 B 直通、O 静音
- **口径**：主输出始终 12ch 3DA；16ch 只作 `audio-core` 内部实验/扩展母线，不用 16ch 作为最终输出
