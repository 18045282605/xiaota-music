---
id: PND-AUDIO-041
title: 自研引擎下 2ch SQ vs 真5.1（Q001）/假7.1.4（Q003）A/B
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, spatial, engine, listening, todo]
source: 对话 2026-12-20 音源问题
evidence: []
related: [CON-AUDIO-024, CON-AUDIO-025, PND-AUDIO-037, PND-AUDIO-031]
owner: 引擎线 / 云屿播放线
---

# 自研引擎下的音源路线 A/B

- **目标**：同曲、同响度匹配（LUFS）、同音量下对比三条输入：① 2ch SQ + 自研上混/空间化；② Q001 真 5.1 FLAC 直入引擎；③ Q003 12ch 软解（5.1 核心+派生）；主观盲听 + 客观测（3DA 12ch 输出/回采或空间感指标），判断自研引擎能否让 2ch SQ 达到或超过 Q003，以及 Q001 是否值得作为主打。
- **当前状态**：todo（未进行）。依赖：QQ 登录恢复（当前 104009）、真车 3DA 可用、12→25 映射/延时验收（`PND-AUDIO-037` 盲听方法、`PND-AUDIO-031`）；平板只能验 2ch 回退。
- **前置条件 / 阻塞**：至少 Q001 与 Q003 各一首完整曲；同响度补偿（Q003 需 +9/+10 dB）；稳定 3DA/2ch 切换与记录。
- **验收标准**：三条输入响度差 ≤1 LU；盲听序列与评分记录；若无显著差异，明确“2ch SQ + 自研引擎已足够”，不追 Q003；若 Q001 明显更优，列为首选多声道源。