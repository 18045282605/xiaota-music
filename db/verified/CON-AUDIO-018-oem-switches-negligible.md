---
id: CON-AUDIO-018
title: loudness/smartVolume/volumeAdaptive/headrest 对稳态粉噪无显著影响
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, dsp, loudness, oem-sdk]
source: aurora06/docs/factory_dsp_overlay.md
evidence: ["外部: /home/user/Doubao/chats/38461143341889794/aurora06/docs/factory_dsp_overlay.md", "外部: C:/Users/Administrator/AppData/Local/Temp/p22_full2.log"]
related: [MEA-20261220-02, CON-AUDIO-004, CON-AUDIO-016, CON-AUDIO-017]
owner: AURORA-06 引擎线
---

# 结论

3DA 12ch 直出下，`loudness / smartVolume / volumeAdaptive / headrest` 四开关 0↔1 对稳态粉噪无显著影响（最大差 0.18–0.30 dB，频带均值 0.05–0.08 dB）。

## 证据

- full2 G3：四开关各做 0↔1，2 trial/项；详见 `MEA-20261220-02`
- 与对方 12-19 实测（loudness 无感）一致

## 边界

- 仅稳态粉噪；动态音乐/行驶噪声下是否有效未验
- 可保持原厂默认，不需要靠这些开关做调音
