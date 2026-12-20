---
id: CON-AUDIO-019
title: p22 scan 12 路逐通道扫频证明 12 路功放通道全部有声
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, 3da, 12ch, measurement]
source: 交接_给测量对话_阿维塔06音频探索大总结_20261220.md
evidence: ["外部: /home/user/Doubao/chats/38461143341889794/aurora06/HANDOFF.md", "外部: C:/Users/Administrator/AppData/Local/Temp/p22_scan12.log"]
related: [MEA-20261220-04, PND-AUDIO-002, PND-AUDIO-004]
owner: AURORA-06 引擎线
---

# 结论

p22 `scan` 模式 12 路逐通道 30→16 kHz 对数扫频，12 路全部有声：`writes=111`、`playState=3`、`err=null`，车机麦 RMS −31.6 ~ −37.9 dBFS。

## 证据

- 实车 34 s，日志 `p22_scan12.log`；逐路 RMS 表见 `MEA-20261220-04`
- 12 路均无短写/无错误，证明协议/打包/12 路输出链路正常

## 边界

- 车机单麦仅证明“存在性”，不能证明物理方位、25 喇叭逐只归属、延时/相位（待 `PND-AUDIO-004`）
