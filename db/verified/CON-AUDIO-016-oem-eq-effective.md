---
id: CON-AUDIO-016
title: 3DA 12ch 下原厂 9 段 EQ b0–b7 约 1:1 生效，b8 无显著响应
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, dsp, eq, oem-sdk]
source: aurora06/docs/factory_dsp_overlay.md
evidence: ["外部: /home/user/Doubao/chats/38461143341889794/aurora06/docs/factory_dsp_overlay.md", "外部: C:/Users/Administrator/AppData/Local/Temp/p22_full2.log"]
related: [MEA-20261220-02, CON-AUDIO-004, CON-AUDIO-017, PND-AUDIO-023]
owner: AURORA-06 引擎线
---

# 结论

3DA 12ch 直出时，原厂 9 段 EQ 确在输出后级生效：b0–b7 逐段 ±3 dB 实测约 1:1（40 Hz–8 kHz）；b8 标称 16 kHz 段在 16k 分析带无显著变化。

## 证据

- full2 G2 逐段 ±3 dB：b0 40 Hz +2.4/−2.5；b1 100–125 +2.9/−3.3；b2 250 ±3.0；b3 500 ±3.0；b4 1k 2.9/−3.0；b5 2k ±3.0；b6 4k 2.9/−2.9；b7 8k 2.9/−2.8；b8 16k 无显著变化
- 测试条件：p22 12ch 3DA16 粉噪，车机麦，2 trial/项；详见 `MEA-20261220-02`
- 总口径见 `CON-AUDIO-004`（HYBRID / FACTORY_IN_CHAIN）

## 边界 / 未决

- b8 无响应原因未定（可能麦/分析链 >10 kHz 衰减或该段无效）→ `PND-AUDIO-023`
- 动态音乐下表现未验；结论仅针对稳态粉噪
