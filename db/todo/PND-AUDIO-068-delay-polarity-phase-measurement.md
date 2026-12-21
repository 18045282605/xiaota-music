---
id: PND-AUDIO-068
title: 0.2.3 P0 延时/极性/相位测量闭环（Chirp/IR + 链路延时扣除）
type: pending
status: todo
confidence: high
date: 2026-12-21
updated: 2026-12-21
vehicle: R3258H241597
tags: [audio, measurement, delay, polarity, phase, todo]
source: 附件 CarTune v2.3.1 逆向拆解摘要（CON-DSP-002/003）；对话 2026-12-21
evidence: ["外部附件: 车调助手CarTune_v2.3.1_逆向拆解与技术补课总结.zip（未入库）"]
related: [CON-DSP-002, CON-DSP-003, PND-AUDIO-067, PND-AUDIO-031, PND-AUDIO-035, PND-AUDIO-036]
owner: DSP 算法工程师 / 引擎线
---

# 0.2.3 P0：延时/极性/相位测量闭环

- 目标：测量侧实现 Chirp/IR 互相关 + 抛物线亚样本到达时间；扣除 3DA 直出/原厂 SDK 链路固定延时；极性用首波脉冲、同反相能量、矢量相位多证据，不以单一 ≥2 dB 自动判反相；输出 `delayMs/polarity`，受 `[0,20] ms`、tau/drift ppm 校验。
- 当前状态：**todo**（0.2.3 DSP/测量线，未开工）；CarTune 的 343 m/s、1 ms≈34.3 cm、左右差 <0.15 ms 居中、≥2 dB 判反相仅为参考；报告原文“34.3 m/s”为笔误。我们须以实测链路延时与校准麦复测为准。
- 前置条件 / 阻塞：PND-AUDIO-067 校准/48k 门禁；PND-AUDIO-035 全频基线；PND-AUDIO-031 12 路→25 喇叭映射与延时对齐验收；PND-AUDIO-036 M1b 实车链。
- 验收标准：合成 IR golden case（已知延时/极性/带噪）通过；实测到达差与卷尺/几何估算交叉校验；链路延时扣除后可复现；极性判定多证据一致，单次/弱 SNR 仅记 provisional；结果入库并附原始 IR/JSON sha256。
