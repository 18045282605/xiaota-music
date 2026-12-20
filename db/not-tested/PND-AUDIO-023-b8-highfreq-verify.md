---
id: PND-AUDIO-023
title: b8 16kHz 段与 >10kHz 分析链外部麦复核
type: pending
status: not_tested
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, dsp, eq, high-frequency]
source: aurora06/docs/factory_dsp_overlay.md
evidence: []
related: [CON-AUDIO-016, MEA-20261220-02]
owner: 测量线 / AURORA-06 引擎线
---

# b8 16kHz 段与 >10kHz 分析链复核

- 目标：确认原厂 b8（标称 16 kHz 段）是否有效，以及车机麦/分析链是否在 >10 kHz 截止导致无变化。
- 当前状态：full2 在 16k 分析带无显著变化，原因未定。
- 方法：外部校准麦 + 高频可信设备复核；记录麦克风型号与分析链带宽。
- 前置：车机在线 + 外部麦设备。
