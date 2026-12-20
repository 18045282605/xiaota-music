---
id: CON-AUDIO-009
title: 网易云非黑胶会员：SQ/母带实际下发极高 HQ 320k mp3
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, netease, quality, vip, conclusion]
source: docs/引擎_真车验收清单_v1.md §4.1
evidence: ["docs/引擎_真车验收清单_v1.md", "docs/真车大测试_20261220.md"]
related: [MEA-20261220-03, PND-AUDIO-010, CON-AUDIO-008]
owner: 引擎线
---

# 结论

**「选音质总是切换失败」根因 = 当前网易云账号非黑胶会员**：点 SQ / 母带均正常下发 `AvtrNE try id=... level=lossless|jymaster -> got=exhigh br=320000 type=mp3` 并重载（无断播、无串曲）；服务端只给 极高 HQ。

- 488 已改反馈文案：`当前网易云账号未开通黑胶会员，「SQ」需会员，实际播放「极高 HQ」`（11:10 实车截图确认）
- `qualityJson.vip` 新增字段，H5 回落行同步
- 真会员逐档实测（母带 / 全景声 7.1.4 / 沉浸环绕 5.1 / 杜比 / SQ）未做 → PND-AUDIO-010
