---
id: PND-AUDIO-035
title: 校准全向麦车内多点全频基线（20 Hz–20 kHz）
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, measurement, calibration, baseline, todo]
source: 对话 2026-12-20 音质完全体缺口分析
evidence: ["https://github.com/18045282605/xiaota-music/pull/2"]
related: [PND-AUDIO-005, PND-AUDIO-023, PND-AUDIO-004, PND-AUDIO-031, MEA-20261220-07]
owner: 云屿测量线
---

# 校准全向麦车内多点全频基线（20 Hz–20 kHz）

- 目标：用带校准文件的全向测量麦，在车内多个座位/人耳位置采集 20 Hz–20 kHz 全频基线，作为“原厂 vs 新引擎是否真提升”的唯一对照底稿。
- 当前状态：**todo**——现有内置麦 P0#2/P0#2b 只可采信 20–8 kHz、单次/态，>10 kHz 有异常不可信（MEA-20261220-06/07）；U7Pro-K 三点位为心型手持麦且原厂声场未旁路，定位结论已撤回（PR #2 ERRATA）；缺真正全频校准基线。
- 采集范围：
  - 点位：主驾左耳/右耳、副驾、后排左/右耳、后排中央（同姿态/同高度/同音量，每个点位至少 2–3 次）；
  - 指标：每声道频响/冲激响应/到达时间（延时）/极性/增益差/失真/底噪/动态余量；全车混合粉噪/ESS 的座位间差异；
  - 对照：原厂快照（surround=2）→ 各 surround 态 A/B（s1/s2/s3/s5/s7）→ 原厂声场/降噪拉平或旁路 → 恢复快照并读回确认；聚焦 >10 kHz 与 b8 16 kHz 段（接 PND-AUDIO-023）。
- 前置条件 / 阻塞：校准全向测量麦 + 声卡/校准文件 + 固定支架；车在线且为安静时段（PND-AUDIO-017）；快照/恢复脚本与探针 APK 就绪。
- 验收标准：原始 WAV/IR + 每点位元数据 + sha256 入新证据目录；全频数据（含可信 >10 kHz）可复核，重复测量一致；结论按证据入 `db/verified/` 或 `db/unverified/`，未完成前不得用于最终调音。
