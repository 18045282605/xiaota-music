---
id: CON-AUDIO-008
title: QQ 音乐 104009 风控阻塞 Q001/Q003（需重新扫码或贴 Cookie）
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, qq, risk-control, source, conclusion]
source: docs/引擎_真车验收清单_v1.md §4.1
evidence: ["docs/引擎_真车验收清单_v1.md", "docs/真车大测试_20261220.md"]
related: [CON-AUDIO-009, MEA-20261220-03, PND-AUDIO-010, PND-AUDIO-016]
owner: 引擎线
---

# 结论

**QQ 音乐源当前被风控（104009 invalidq），QQ 专属项（Q001 6ch FLAC、Q003 7.1.4）继续阻塞**。

- `RiskBlockedException` 104009 invalidq：三通道全拒；QQ 曲 ~0.6 s 内 onPlayerError
- 匿名 vkey 实测 104003 不可行 → **必须用户重新扫码 / 贴 Cookie（账号页）**；换热点可再试
- 网易源可播；486 实车 QQ→网易跨源兜底正常（《盛夏的果实》完整播放，非 30 s 试听）
- 487 起兜底/队列优先非会员曲（freeQueue），网易 30 s 试听自动跳下一首非会员曲
