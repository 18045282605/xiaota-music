---
id: MEA-20261220-03
title: 第二轮实车 485→488 验收（看门狗修复、通话态、QQ 风控、音质/兜底）
type: measurement
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, 3da, cloudisle-485, cloudisle-488, measurement]
source: docs/引擎_真车验收清单_v1.md §4.1
evidence: ["docs/引擎_真车验收清单_v1.md", "docs/真车大测试_20261220.md"]
related: [CON-AUDIO-006, CON-AUDIO-007, CON-AUDIO-008, CON-AUDIO-009, MEA-20261220-01]
owner: 引擎线
---

# 实测记录 · 2026-12-20 10:00–11:15（云屿 485→488）

- 被测对象：云屿 485 / 486 / 487 / 488（com.cloudisle.music）
- 实车：R3258H241597 / Android 12 (API 31) / 活跃 user 12
- 取证方式：PC 端 adb logcat -v time 流式落盘、dumpsys telecom / audio、截图

## 已通过 / 已定性

- **485 看门狗修复**：10:09 冷启 configure → route=3DA 后 >8 s 不再 −101；换曲/切音质全程 route=3DA
- **486 冷启失败根因 = 车机蓝牙通话态**：dumpsys telecom HFP Call ACTIVE；dumpsys audio MODE_IN_CALL（10:38:33 起，10:55:01 回 MODE_NORMAL）；AudioPolicy `direct output can not be supported when in call` ×152 → 3DA 建轨被系统拒（routed=2:bus0_media_out、status −38）→ 旧逻辑误锁 failedThisBoot。487 改为瞬态回退（in-call 不锁），通话结束自动 onRouteReallowed 重载当前曲
- **487/488 冷启成功复验**（10:55、10:58、11:11 三次）：`AudioTrack built ... pref=true dev=29:bus10_3da_out routed=29:bus10_3da_out` → `3DA track ready ... out=48000/12ch` → `route=3DA`
- **QQ 104009 invalidq 定性**：三通道全拒；匿名 vkey 实测 104003 不可行 → 必须用户重新扫码/贴 Cookie（账号页）
- **跨源兜底 QQ→网易（486）**：`qq unavailable -> cross-source fallback` → ne=277382《盛夏的果实》完整播放 1:51/2:10（非 30 s 试听）；487 起兜底/队列优先非会员曲（freeQueue）
- **音质切档定性**：当前网易云账号非黑胶会员；点 SQ/母带正常下发 `level=lossless|jymaster -> got=exhigh br=320000 type=mp3` 并重载（无断播无串曲）；488 已改文案「当前网易云账号未开通黑胶会员，『SQ』需会员，实际播放『极高 HQ』」（11:10 截图）
- **UI JS 两处 486 修复销账**：点底栏音源胶囊 网易→QQ 切源成功、无 srcOn/renderGuard 报错（11:03）；488 音质面板打开/点选/重载全程无 JS 报错
- **488 装车**：84,098,762 B，sha256 `a8d0dbe641ef08012893c6b61a900abe37b22e77cfee57843601ea98e9321c28`，HDB 直装 user 12 OK（11:09:18）

## 并发干扰

- 10:57–11:04 另一会话探针 `com.probe.p22` 多次 force-stop 云屿（10:57:43、10:59:05、11:04:02），10:59:56 shell `setEnabledSetting com.cloudisle.music newState=3 (DISABLED_USER)`（11:03:08 `pm enable --user 12` 恢复）→ 期间 UI 自动化结果不作数

## 处置 / 下一步

- 488 遗留验收见 PND-AUDIO-016；独占时间窗见 PND-AUDIO-017
- 长播/暂停/切歌/seek/手动切路由复验见 PND-AUDIO-008
