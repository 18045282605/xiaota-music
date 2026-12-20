---
id: PND-AUDIO-016
title: 488 真车遗留验收（QQ 账号恢复、Phase B 面板、通话态瞬态回退全链路）
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, cloudisle-488, verify, todo]
source: docs/引擎_真车验收清单_v1.md §4.2
evidence: []
related: [CON-AUDIO-007, CON-AUDIO-008, MEA-20261220-03, PND-AUDIO-012]
owner: 引擎线 / 云屿线
---

# 488 真车遗留验收

- QQ 账号恢复：用户重新扫码 / 贴 Cookie 后复测 QQ 起播、逐档音质（含 Q001 6ch FLAC / 全景声）、跨源兜底不再触发
- 通话态瞬态回退全链路：通话中冷启 `route=2CH reason=in-call(direct-out-refused)` 且不写 `failedThisBoot` → 挂断 `call ended -> allow 3DA retry` → `route reallowed -> reload idx=...` → `route=3DA`
- Phase B 面板：`#os-dsp-btn` 打开无 JS 报错；`AvtrOriginalSound: refresh surround=... eqMode=... bands=...` 9 段读值日志；「刷新守卫检查」eqGuardReport、诊断 eqDiagnostics；快照保存/导出/导入/原厂恢复；profiles
- Phase B 路由点 AUTO / THREE_DA / STEREO_2CH 即时生效（同 PND-AUDIO-013）
- 3DA 统计行 `writtenUs` 恒 0 待查（疑打印字段）
- 当前状态：**todo**——485/487/488 已装车，上述项被抢屏/风控/通话态挡住未销账
