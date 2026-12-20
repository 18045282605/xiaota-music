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
- 2026-12-20 15:25 更新：`MEA-20261220-08` 的三点位短音 + 后排中央 ESS 原始读数虽已取得，但受心型手持麦朝向未控与原厂声场/DSP 未旁路混杂，定位结论已撤回/降级为 unverified（详见 `evidence/20261220-R597-p01/ERRATA.md`）；**不视为有效空间回采**，完整 12ch 空间/频响回采仍待受控复测与 `PND-AUDIO-031`。12 路存在性验证仍以 `MEA-20261220-04` / `CON-AUDIO-019` 为准。