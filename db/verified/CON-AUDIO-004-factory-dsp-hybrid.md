---
id: CON-AUDIO-004
title: 原厂 DSP 叠加结论 = HYBRID / FACTORY_IN_CHAIN（12-19「EQ 不叠加」撤回）
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, oem-dsp, eq, surround, conclusion]
source: docs/裁决_20261220.md
evidence: ["docs/裁决_20261220.md", "docs/引擎_真车验收清单_v1.md", "docs/真车大测试_20261220.md", "外部: measurements/from_cloudisle/p0_2_eq_overlay_results.json (sha256 4840f3d666bbdf833822f26d29e1931ebc76aa34ea65074c0cceb756f53d50a3)", "外部: aurora06/docs/factory_dsp_overlay.md"]
related: [MEA-20261219-01, MEA-20261220-02, MEA-20261220-06, MEA-20261220-07, CON-AUDIO-005, CON-AUDIO-022, CON-AUDIO-023, CON-AUDIO-014, CON-AUDIO-015, PND-AUDIO-005, PND-AUDIO-014]
owner: 引擎线
---

> **2026-12-20 13:18 修订（CON-AUDIO-022/023、MEA-20261220-06/07）**：五态实测表明用户 9 段 EQ **仅在 `surround=1` 生效**；`s2/s3/s5/s7` 均屏蔽用户 EQ（两条 SDK 路径都无响应）。full2 G2 的 1:1 数据应是在 s1 下测得（原文 G2 surround=2 标注有误）；G0 的 <0.16 dB 是 s2 屏蔽 EQ 所致，而非「读回≠生效」。工程上默认 pin `surround=2` 即绕开用户 EQ 与 s1/s3/s5/s7 染色；只有选择 `surround=1` 才必须把 9 段写平并读回（s3/s5/s7 也屏蔽用户 EQ，但有各自声场染色）。HYBRID 原则保留，具体 surround 取值待 P0 #2b 五态复测定。

# 结论

**3DA 12ch 直出不是 bypass 原厂 DSP，原厂叠加结论 = `HYBRID / FACTORY_IN_CHAIN`**：

- 原厂 9 段 EQ **b0–b7（40 Hz–8 kHz）约 1:1 生效**（逐段写 ±3 dB 实测 +2.4 ~ +3.0 / −2.5 ~ −3.3 dB）——**仅在 `surround=1` 等非 2 模式；`surround=2` 下用户 EQ 被屏蔽（CON-AUDIO-022 实测）**
- 声场 `setSurroundMode(1/2/3/5/7)` 多频段染色：s1 400/500 +2.1 dB；s3 400/500 +2.6/+2.3、630–1k −1.3、3.15–8k −1；s5 40–100 +2.7~+4.2、3.15/4k **+5.0 dB**；s7 160–250 **−3.8~−4.9 dB**、3.15–8k −2~−5.8 dB
- loudness / smartVolume / volumeAdaptive / headrest 稳态 ≤0.3 dB 无显著影响（两线一致）
- b8 16 kHz 无响应待外部麦复核（CON-AUDIO-014）

## 撤回记录

- 2026-12-19 云屿测量线 P0 #2 的「写 0 无变化 → EQ 不叠加」**撤回**：当时在 `surround=2` 下写平（+0.18 dB / max −1.0 dB@2k），而 s2 本身屏蔽用户 EQ，等于没改
- 2026-12-20 13:00 再次更正：full2 的 G0（s2 原样 vs flat <0.16 dB）是 **s2 屏蔽 EQ** 的结果；G2（±3 dB 1:1）实为 **s1** 下测得（原文标注 s2 有误）；「读回快照 ≠ 后级生效 / 只有 basic 生效」的 CON-AUDIO-005 归因已被 CON-AUDIO-022 推翻

## 工程策略（HYBRID）

- 引擎启动时**显式 pin 原厂后级**：读回并固定 `surround=2`（屏蔽用户 EQ/声场染色）+ 9 段全 0 写入并读回（切到 s1 时的必要保险）+ 其余开关快照留底
- 退出/强杀/崩溃看门狗**恢复原厂快照**；原厂快照/恢复从可选项升级为 M1 必做真车项
- P0 #2b 钉死 surround 取值前，先冻结现场原厂状态 s2；调音/测量前必须显式写定 + 读回（PND-AUDIO-005 / PND-AUDIO-014）

## 适用范围 / 边界

- 基于稳态粉噪 / ESS 扫频的频响；动态/听感未测；G4/G5（SoundSimulation、普通 2ch 对照）未跑
- 同一车机 R3258H241597 + 云屿 484 直出路径实测
