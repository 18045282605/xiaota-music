---
id: PND-AUDIO-069
title: 0.2.3 P0 三道守卫 + limiter/LUFS 验收集成（保持现有口径）
type: pending
status: todo
confidence: high
date: 2026-12-21
updated: 2026-12-21
vehicle: R3258H241597
tags: [audio, dsp, guard, loudness, limiter, todo]
source: 附件 CarTune v2.3.1 逆向拆解摘要（CON-DSP-003）；CON-AUDIO-013 / CON-AUDIO-032；对话 2026-12-21
evidence: ["外部附件: 车调助手CarTune_v2.3.1_逆向拆解与技术补课总结.zip（未入库）", "db/verified/CON-AUDIO-032-m1b-12ch-dsp-chain.md"]
related: [CON-DSP-003, CON-AUDIO-013, CON-AUDIO-032, PND-AUDIO-009, PND-AUDIO-036, PND-AUDIO-068]
owner: DSP 算法工程师 / 引擎线
---

# 0.2.3 P0：三道守卫 + limiter/LUFS 验收集成

- 目标：把既有三道守卫（`cap_curve 8.0` → `cap_side 2.5` 软 1.2 → `cap_modal 7.0` rel，80–170 Hz，只看主 PEQ+生效 AutoEQ 静态合成曲线）与 limiter −1.0 dBFS、BS.1770-4 LUFS −20.0±0.1 做成一体验收：输出 `GuardReport`（ok/maxPeakDb/modalMaxDb/sideWorstDb/hits/softHits）+ LUFS/真峰值/3DA16 44,472 B 校验，随预设导出。
- 当前状态：**todo**（0.2.3 DSP/引擎线，未开工）；M1b 12 路链已有守卫/limiter/响度实现（CON-AUDIO-032、CON-AUDIO-013），本条补验收与报告固化，不改写历史契约；CarTune 深谷保护/峰值仿真/安全音量只可作候选诊断，不新增第二套阈值，不引入其 5 轮求解器/±12 dB/7ch 仿真。
- 前置条件 / 阻塞：PND-AUDIO-067/068 测量输入；CON-AUDIO-032 12 路链；PND-AUDIO-036 M1b 实车验收；PND-AUDIO-009 响度参考/随速实车。
- 验收标准：守卫顺序/rel 口径回归单测；超限曲线域回缩不破坏 `amount=0` 旁路；1 kHz −20 dBFS 立体声读数 −20.0±0.1 LUFS；真峰值/limiter −1.0 dBFS 有记录；`GuardReport` 序列化进预设伴随报告；实车按 PND-AUDIO-036 复验。
