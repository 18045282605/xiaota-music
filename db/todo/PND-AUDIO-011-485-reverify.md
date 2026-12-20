---
id: PND-AUDIO-011
title: 485 编译上车复验（看门狗修复 + 显式切路由清锁）
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, 3da, reverify]
source: docs/真车大测试_20261220.md
evidence: []
related: [CON-AUDIO-002, MEA-20261220-01]
owner: 引擎线
---

# 485 编译上车复验

- 目标：合并 cloudisle `dd9ab10`（看门狗只在 playing 计时 + 显式切路由清 `failedThisBoot`）→ 编 485 → 上车。
- 当前状态：未进行（`dd9ab10` 在 cloudisle 本地未 push / 未编译）。
- 验收顺序：冷启 3DA 不回落（>8 s 不应再 −101，`dumpsys media.audio_flinger` 一直挂 DIRECT 线程）→ 暂停 15 s 再播 → 切歌 / seek 各 10 次 → Phase B 依次点 2ch / 3DA / 自动看诊断行 → 「刷新守卫检查」→ 快照保存 / 导出 / 恢复原厂快照 → 9 段均衡器读值 → 网易 / 酷狗音质逐档切并核对勾选项与底栏一致。
