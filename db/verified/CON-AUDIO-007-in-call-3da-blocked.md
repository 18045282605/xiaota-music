---
id: CON-AUDIO-007
title: 蓝牙通话态（MODE_IN_CALL）下系统拒绝 3DA direct 输出
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, 3da, in-call, routing, conclusion]
source: docs/引擎_真车验收清单_v1.md §4.1
evidence: ["docs/引擎_真车验收清单_v1.md", "docs/真车大测试_20261220.md"]
related: [CON-AUDIO-006, MEA-20261220-03, PND-AUDIO-016]
owner: 引擎线
---

# 结论

**车机处于蓝牙通话态时，3DA direct 输出不可用是系统限制（非代码回归）**。

- 486 冷启失败现场：`dumpsys telecom` HFP Call ACTIVE；`dumpsys audio` `MODE_IN_CALL`（10:38:33 起，10:55:01 回 `MODE_NORMAL`）；AudioPolicy 打印 `direct output can not be supported when in call` 152 次
- 后果：3DA 建轨被拒（`routed=2:bus0_media_out`、`status -38`）→ 旧逻辑误锁 `failedThisBoot` 整进程 2ch
- 487 修复：通话中改为**瞬态回退**（in-call 不写 failedThisBoot），挂断后 `onRouteReallowed` 自动重载当前曲
- 复现与全链路验证（冷启 route=2CH reason=in-call(direct-out-refused) → 挂断 → allow 3DA retry → reload → route=3DA）见 PND-AUDIO-016

## 适用范围

- R3258H241597 / Android 12 / 云屿 486–488；其他车型/系统版本未证
