---
id: PND-AUDIO-039
title: 酷狗 蝰蛇全景声3.0 / 杜比全景声实取核验
type: pending
status: not_tested
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, kugou, spatial, source, pending]
source: 对话 2026-12-20 小塔音乐引擎
evidence: []
related: [PND-AUDIO-038, PND-AUDIO-040]
owner: 引擎线 / 云屿播放线
---

# 酷狗空间音质核验

- **目标**：用酷狗超级 VIP 账号实测两条线：① 蝰蛇全景声 3.0（官方口径为算法生成 7.1.4/`QUALITY_VIPER`）；② 杜比全景声（部分歌的真 Dolby Atmos 音轨）。记录真实 quality code、容器、声道数、是否私有编码/Dolby 编码。
- **当前状态**：not_tested。当前无酷狗超级 VIP，云屿酷狗面板只有母带/SQ；蝰蛇算法生成说法未用实流验证。
- **前置条件 / 阻塞**：酷狗超级 VIP 账号；杜比档需设备/解码授权；酷狗加固 so 的风控/取流链可能阻塞。
- **验收标准**：每档至少 1–2 首取到真实流并落 MEA + CON；若只有 2ch 渲染成品，明确标为“假多声道/App 渲染”；若为 Dolby 对象流，记录解码许可边界。