---
id: CON-DSP-003
title: CarTune 与 AURORA-06 三处硬冲突（10 段目标 / 三道守卫 / BS.1770-4）
type: conclusion
status: unverified
confidence: medium
date: 2026-12-21
updated: 2026-12-21
vehicle: none
tags: [cartune, conflict, target-curve, curve-guard, bs1770]
source: 附件 车调助手CarTune_v2.3.1_逆向拆解与技术补课总结.zip（静态逆向报告，分析日期 2026-12-20）；仓库既有口径 CON-AUDIO-013 / CON-AUDIO-032 / CON-DSP-002
evidence: ["外部附件: 车调助手CarTune_v2.3.1_逆向拆解与技术补课总结.zip（未入库）", "db/verified/CON-AUDIO-013-loudness-gain-constants.md", "db/verified/CON-AUDIO-032-m1b-12ch-dsp-chain.md"]
related: [CON-DSP-002, CON-DSP-004, CON-AUDIO-013, CON-AUDIO-032, PND-AUDIO-069]
owner: DSP 算法工程师 / 引擎线
---

# 结论

CarTune 的调音/测量口径不能替换 AURORA-06 既有口径；以下三处为**硬冲突**，UI、求解器与文档不得混用：

| # | 维度 | CarTune v2.3.1 口径 | AURORA-06 口径（权威） | 判定 |
|---|---|---|---|---|
| 1 | 目标曲线 / 网格 | 31 段 1/3 oct；三套目标曲线：平直、车内经典（<100 Hz +6 dB 架、6 dB/oct 回落；>1 kHz 每十倍频 −3 dB）、House（<80 Hz +8 dB）；报告未给标准引用 | 10 段 `CABIN10`：60 / 90.3 / 118.3 / 149.1 / 230 / 480 / 910 / 2000 / 3600 / 14000 Hz；0 段 LS 60 Hz、9 段 HS 14 kHz、中间 PK Q=1.414；目标本身为 provisional，待实车验证 | **冲突，不适用**：31 段仅可做 RTA 显示，不作求解/守卫网格；三套目标曲线不引入 |
| 2 | 三道守卫 / 求解 | 深谷 `dev<−4 dB` 不硬拉、温和补 ≤+2.0 dB Q≈1.4；驻波削峰 `min(9,超出)` Q≈2.8；5 轮闭环（步长 0.42/0.28，上限 2.2/1.0 dB），增益硬上限 3.8/3.0/3.5/3.0 dB；7 路峰值仿真 >−1 dBFS 全通道等比回退至约 1.1 dB headroom；PEQ ±12 dB | 三道守卫固定顺序：`cap_curve 8.0 dB` → `cap_side 2.5 dB（软 1.2；230/480/910/2000/3600/14000 Hz）` → `cap_modal 7.0 dB（rel；80–170 Hz）`；只看主 PEQ + 生效 AutoEQ 的静态合成曲线，不含 preamp/compensation/vocalRider/limiter；超限曲线域二分回缩；求解器 λ=0.3、主动集、抬谷 +3/削峰 −6、深谷 >6 dB 只提示；limiter 默认 −1.0 dBFS | **冲突，不替换**：保留我们三道守卫/求解器；CarTune 深谷保护/峰值仿真/安全音量仅可作候选诊断，不得新增第二套阈值 |
| 3 | 响度 / 声压 | SPL/Leq（A/C/Z 计权）+ UMIK Sens Factor 绝对声压校准；安全音量 0.10–0.85；报告未涉及 BS.1770-4 LUFS/真峰值 | BS.1770-4 K 加权（De Man 系数）、400 ms 块/100 ms 步长、−70/−10 门限；参考信号 −20.0±0.1 LUFS；真峰值；limiter −1.0 dBFS；`AudioTrack.volume` 恒 1.0f | **冲突/不适用**：SPL≠LUFS，禁止换算；CarTune 安全音量是输出幅度 clamp，不是响度合规；不得用 SPL/Leq 充当 LUFS 或替代 limiter |

## 其它不适用（摘要，详见 CON-DSP-004）

- 13ch / 三套系统架构（6 被动、8 主动 2 分频、13 主动 3 分频）与 3 衔接点 → 我们是 12ch 逻辑 + 16 内部母线、LR24 60/120，按实车拓扑重定。
- CarTune 固定 44.1 kHz 合成 vs 48 kHz 分析/导出 → 双轨反模式；我们强制 48 kHz 单源（48k 下 1 ms=48 samples）。
- 100 分制评分/扣分 → 与 `GuardReport`（ok/maxPeakDb/modalMaxDb/sideWorstDb/hits/softHits）口径不同，不作为权威输出。

## 证据与边界

- 来源为 CarTune v2.3.1 静态逆向报告（2026-12-20）；领域类名/公式/阈值来自反编译精读，未独立复核 APK，未实车验证。
- 报告原文“声速 34.3 m/s”为笔误，应为 343 m/s（1 ms≈34.3 cm）；该值仅作测量参考，不进入 DSP 参数。
- 本条目不改变任何既有 db 结论；如未来需调整 CABIN10/三道守卫，另走契约变更评审。
