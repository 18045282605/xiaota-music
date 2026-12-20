---
id: PND-AUDIO-037
title: 原厂 vs 新引擎受控盲听 A/B（音质提升结论门）
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, listening, abx, sound-quality, todo]
source: 对话 2026-12-20 音质完全体缺口分析
evidence: []
related: [PND-AUDIO-035, PND-AUDIO-036, PND-AUDIO-010, PND-AUDIO-007, PND-AUDIO-032]
owner: 云屿调音线 / 产品验收
---

# 原厂 vs 新引擎受控盲听 A/B（音质提升结论门）

- 目标：在同车、同音量（如 STREAM_MUSIC=13）、同曲目、同座位、同录音条件下，盲听比较“原厂直通/HYBRID pin”与“新引擎 12 路 DSP 输出”，确认是否存在可感知、可重复、统计上站得住的提升；这是对外宣称“音质质的提升”前必须过的一关。
- 当前状态：**todo**——现有只有单测/仪器读数，尚无原厂 vs 新引擎的盲听 A/B；`PND-AUDIO-010` 的 16ch/SpatialRenderer A/B 也不等于整体音质盲听结论。
- 设计口径：
  - 材料：多类型曲目（人声、低频、大动态、声场/现场、高频细节），至少覆盖流行/古典/电子；统一解码与采样链路；
  - 序列：AB 随机化/ABX，隐藏当前模式；至少 3 轮，记录听者、座位、音量、曲目、切换时点、正确率/偏好评分与理由；
  - 维度：频响平衡、低频干净度与量感、声场宽度/结像、失真/毛刺、响度一致性、长时间耐听度；同步记录仪器指标（引用 PND-AUDIO-035 基线）。
- 前置条件：PND-AUDIO-035 校准全频基线完成、PND-AUDIO-036 M1b 实车链通过、PND-AUDIO-032 surround 默认策略定稿；同响度校准避免音量偏置。
- 验收标准：盲听记录与统计结果入库；若未达到预设的可重复/显著标准，结论必须写“未证明提升”，不得在文档或对外表述中宣称“质的提升”。
