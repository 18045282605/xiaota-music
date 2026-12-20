---
id: PND-AUDIO-040
title: QQ Q005 4.0 / 杜比 D101/D009/D005 / DTS:X DT03 取流与结构抽查
type: pending
status: not_tested
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, qq, spatial, source, pending]
source: 对话 2026-12-20 小塔音乐引擎（云屿 477 实测）
evidence: ["对话 2026-12-20 00:57 云屿 477 实测记录"]
related: [CON-AUDIO-024, CON-AUDIO-025, CON-AUDIO-008, PND-AUDIO-010]
owner: 引擎线 / 云屿播放线
---

# QQ 高阶全景声档位取流抽查

- **目标**：在有效 QQ 超级会员 cookie 下，对多首曲抽检 `Q005` 4.0（OGG）、`D101/D009/D005`（AJOC/EAC3 杜比）、`DT03`（DTS:X）；记录 vkey、CDN 状态码、容器、声道数、是否需 Dolby 授权/私有解码。
- **当前状态**：not_tested。477 实测测试曲 `Q005 / DTS:X / 杜比` 返回 CDN 404 或权限 104003，自动回落 SQ；可能是曲目无资源或权限问题，未拿到真实流。当前 489 `qqProbe` 返回 104009 invalidq，无法重取。
- **前置条件 / 阻塞**：用户重新扫码恢复 QQ 登录态；准备 Dolby/DTS 解码或至少能读头/流分析；换 2–3 首歌区分“曲目无资源”与“账号/设备无权限”。
- **验收标准**：每个前缀至少 2 首歌各落 MEA + CON；失败也记录具体状态码与回落路径；若 Q005 也出现重复/派生通道，同样按 `CON-AUDIO-024` 方法核验。