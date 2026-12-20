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
related: [MEA-20261219-01, MEA-20261220-02, CON-AUDIO-005, CON-AUDIO-014, CON-AUDIO-015, PND-AUDIO-005, PND-AUDIO-014]
owner: 引擎线
---

# 结论

**3DA 12ch 直出不是 bypass 原厂 DSP，原厂叠加结论 = `HYBRID / FACTORY_IN_CHAIN`**：

- 原厂 9 段 EQ **b0–b7（40 Hz–8 kHz）约 1:1 生效**（逐段写 ±3 dB 实测 +2.4 ~ +3.0 / −2.5 ~ −3.3 dB）
- 声场 `setSurroundMode(1/2/3/5/7)` 多频段染色：s1 400/500 +2.1 dB；s3 400/500 +2.6/+2.3、630–1k −1.3、3.15–8k −1；s5 40–100 +2.7~+4.2、3.15/4k **+5.0 dB**；s7 160–250 **−3.8~−4.9 dB**、3.15–8k −2~−5.8 dB
- loudness / smartVolume / volumeAdaptive / headrest 稳态 ≤0.3 dB 无显著影响（两线一致）
- b8 16 kHz 无响应待外部麦复核（CON-AUDIO-014）

## 撤回记录

- 2026-12-19 云屿测量线 P0 #2 的「写 0 无变化 → EQ 不叠加」**撤回**：当时只做了「CUSTOMIZE 快照 → 写 0」（+0.18 dB / max −1.0 dB@2k），后级本就近 default/flat，等于没改；未做写非零对照
- 与 AURORA-06 线 full2 的 G0（读回 CUSTOMIZE vs flat <0.16 dB）+ G2（±3 dB 1:1）合起来自洽：**读回快照 ≠ 后级生效值**（CON-AUDIO-005）

## 工程策略（HYBRID）

- 引擎启动时**显式 pin 原厂后级**：9 段全 0 写入并读回 + 写定一个 surround 并读回 + 其余开关快照留底
- 退出/强杀/崩溃看门狗**恢复原厂快照**；原厂快照/恢复从可选项升级为 M1 必做真车项
- P0 #2b 钉死 surround 取值前，先冻结现场原厂状态 s2；调音/测量前必须显式写定 + 读回（PND-AUDIO-005 / PND-AUDIO-014）

## 适用范围 / 边界

- 基于稳态粉噪 / ESS 扫频的频响；动态/听感未测；G4/G5（SoundSimulation、普通 2ch 对照）未跑
- 同一车机 R3258H241597 + 云屿 484 直出路径实测
