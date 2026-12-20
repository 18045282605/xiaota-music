---
id: PND-AUDIO-002
title: 12 通道逐通道回采未做（完整空间/25喇叭定位待补）
type: pending
status: not_tested
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, 3da, capture, checklist]
source: docs/真车大测试_20261220.md
evidence: ["外部: /home/user/Doubao/chats/38461143341889794/aurora06/HANDOFF.md"]
related: [CON-AUDIO-001, MEA-20261220-04, CON-AUDIO-019, PND-AUDIO-004]
owner: 测量线 / AURORA-06 引擎线
---

# 12 通道逐通道回采

- 目标：确认 12 个通道（FL FR FC LFE BL BR SL SR TFL TFR TBL TBR）物理输出对应正确。
- 2026-12-20 更新：开发侧 p22 `scan` 已完成 12 路逐通道扫频存在性验证（`MEA-20261220-04` / `CON-AUDIO-019`），12 路全部有声。
- 仍未做：单麦无法定位，25 喇叭物理方位映射、完整 12ch 空间/频响回采、延时/相位待 `PND-AUDIO-004`。
- 2026-12-20 阶段一更新：U7Pro 三点位短音 + 后排中央 12 路 ESS 已完成（`MEA-20261220-08`），12 路逐通道回采已取得有效数据；完整 25 喇叭映射与延时验收仍待 `PND-AUDIO-031`。